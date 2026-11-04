package vn.acq.simulator;

import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.*;
import vn.acq.simulator.napas.connection.PersistentNapasConnection;
import vn.acq.simulator.transaction.port.RetailTransport;
import vn.acq.simulator.iso8583.CodecException;
import vn.acq.simulator.transport.FrameDecoder;
import vn.acq.simulator.transport.TcpConnectionManager;
import vn.acq.simulator.transport.TcpConnectionManager.WriteState;

class TcpConnectionTest {
    // Fixture tự viết theo framing ASCII4 của lab, không lấy từ encoder.
    private static final byte[] FIRST="02000000000000000000".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SECOND="02100000000000000000".getBytes(StandardCharsets.US_ASCII);
    @Test void fragmentedThenCoalescedFrames() throws Exception {
        var decoder=new FrameDecoder(32);
        assertThat(decoder.feed(ByteBuffer.wrap("00".getBytes(StandardCharsets.US_ASCII)))).isEmpty();
        assertThat(decoder.feed(ByteBuffer.wrap("200200000".getBytes(StandardCharsets.US_ASCII)))).isEmpty();
        var frames=decoder.feed(ByteBuffer.wrap("0000000000000002002100000000000000000".getBytes(StandardCharsets.US_ASCII)));
        assertThat(frames).hasSize(2);assertThat(frames.get(0)).isEqualTo(FIRST);assertThat(frames.get(1)).isEqualTo(SECOND);
    }
    @Test void malformedAndOversizedDecoderCannotBeReused(){
        for(String header:List.of("0019","0033","00x0")){
            var decoder=new FrameDecoder(32);
            assertThatThrownBy(()->decoder.feed(ByteBuffer.wrap(header.getBytes(StandardCharsets.US_ASCII)))).isInstanceOf(CodecException.class);
            assertThatThrownBy(()->decoder.feed(ByteBuffer.wrap("002002000000000000000000".getBytes(StandardCharsets.US_ASCII)))).isInstanceOf(CodecException.class);
        }
    }
    @ParameterizedTest(name="decoder suffix={0}, split={1}")
    @CsvSource({"00x0,false","00x0,true","0033,false","0033,true"})
    void decoderPreservesCompletedPrefixBeforeTerminalFault(String badHeader,boolean split){
        var decoder=new FrameDecoder(32);var frames=new ArrayList<byte[]>();
        String valid="002002100000000000000000";
        var chunks=split?List.of(valid,badHeader+valid):List.of(valid+badHeader+valid);
        CodecException fault=null;
        for(String chunk:chunks){
            try{
                frames.addAll(decoder.feed(ByteBuffer.wrap(chunk.getBytes(StandardCharsets.US_ASCII))));
                decoder.throwIfFailed();
            }catch(CodecException invalid){fault=invalid;break;}
        }
        assertThat(frames).as("completed prefix survives independently of feed boundaries").hasSize(1);
        assertThat(frames.getFirst()).isEqualTo(SECOND);
        assertThat(fault).isNotNull();
        assertThat(fault.code).isEqualTo("00x0".equals(badHeader)?"FRAME_HEADER":"FRAME_LENGTH");
        assertThatThrownBy(()->decoder.feed(ByteBuffer.wrap(valid.getBytes(StandardCharsets.US_ASCII)))).isInstanceOf(CodecException.class);
    }
    @ParameterizedTest(name="socket suffix={0}, split={1}")
    @CsvSource({"00x0,false","00x0,true","0033,false","0033,true"})
    void readerDeliversCompletedPrefixExactlyOnceBeforeTerminalFault(String badHeader,boolean split)throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var prefix=new CountDownLatch(1);var lost=new CountDownLatch(1);
        var received=new LinkedBlockingQueue<byte[]>();
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection()){
            server.setSoTimeout(2000);
            manager.register(UUID.randomUUID(),settings(server,Map.of("maxFrameBytes",32)),(body,at)->{
                if(Arrays.equals(body,FIRST)){
                    entered.countDown();try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                    return;
                }
                received.add(body);if(Arrays.equals(body,SECOND))prefix.countDown();
            },lost::countDown);
            try(var socket=server.accept()){
                // Chặn callback warmup để toàn bộ đoạn coalesced nằm sẵn trong TCP receive buffer.
                socket.getOutputStream().write("002002000000000000000000".getBytes(StandardCharsets.US_ASCII));
                assertThat(entered.await(1,TimeUnit.SECONDS)).isTrue();
                String valid="002002100000000000000000";
                if(split){
                    socket.getOutputStream().write(valid.getBytes(StandardCharsets.US_ASCII));release.countDown();
                    assertThat(prefix.await(1,TimeUnit.SECONDS)).isTrue();
                    socket.getOutputStream().write((badHeader+valid).getBytes(StandardCharsets.US_ASCII));
                }else{
                    socket.getOutputStream().write((valid+badHeader+valid).getBytes(StandardCharsets.US_ASCII));release.countDown();
                }
                assertThat(lost.await(1,TimeUnit.SECONDS)).isTrue();
                assertThat(received.poll()).as("valid response is delivered before terminal framing fault").isEqualTo(SECOND);
                assertThat(received.poll()).as("terminal framing fault follows the valid response").isEmpty();
                assertThat(received).as("neither completed prefix nor bytes after fault are replayed").isEmpty();
                socket.setSoTimeout(500);
                assertThat(socket.getInputStream().read()).isEqualTo(-1);
            }finally{release.countDown();}
        }finally{release.countDown();}
    }
    @Test void readerFeedsFragmentedAndCoalescedFrames()throws Exception{
        var received=new LinkedBlockingQueue<byte[]>();
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection()){
            manager.register(UUID.randomUUID(),settings(server,Map.of()),(body,at)->received.add(body),()->{});
            try(var socket=server.accept()){
                socket.getOutputStream().write("00200200".getBytes(StandardCharsets.US_ASCII));
                assertThat(received.poll(40,TimeUnit.MILLISECONDS)).isNull();
                socket.getOutputStream().write("0000000000000000002002100000000000000000".getBytes(StandardCharsets.US_ASCII));
                assertThat(received.poll(1,TimeUnit.SECONDS)).isEqualTo(FIRST);
                assertThat(received.poll(1,TimeUnit.SECONDS)).isEqualTo(SECOND);
            }
        }
    }
    @Test void bodySendFramesOnceAndReturnsOnlyWriteEvidence()throws Exception{
        try(var server=new ServerSocket(0);var manager=new TcpConnectionManager(settings(server,Map.of("host","localhost")),(body,at)->{},()->{})){
            assertThat(manager.send(FIRST).state()).isEqualTo(WriteState.WRITTEN);
            try(var socket=server.accept()){
                socket.setSoTimeout(200);
                assertThat(socket.getInputStream().readNBytes(24)).isEqualTo("002002000000000000000000".getBytes(StandardCharsets.US_ASCII));
                assertThatThrownBy(()->socket.getInputStream().read()).isInstanceOf(SocketTimeoutException.class);
                assertThat(manager.send(new byte[10000]).state()).isEqualTo(WriteState.NOT_SENT);
                assertThat(manager.sendFrame(new byte[32*1024*1024],()->{throw new AssertionError("no intent");},()->{}).state()).isEqualTo(WriteState.NOT_SENT);
                assertThat(manager.sendFrame("002002000000000000000000".getBytes(StandardCharsets.US_ASCII),()->{},()->{throw new IllegalStateException("secret");}).state()).isEqualTo(WriteState.UNCERTAIN);
            }
        }
    }
    @Test void disconnectCallbackFailurePreservesUncertainWriteEvidence()throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var server=new ServerSocket(0);var manager=new TcpConnectionManager(settings(server,Map.of()),(body,at)->{
            entered.countDown();try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        },()->{throw new IllegalStateException("private provider failure");})){
            manager.start();
            try(var peer=server.accept()){
                peer.getOutputStream().write("002002000000000000000000".getBytes(StandardCharsets.US_ASCII));
                assertThat(entered.await(1,TimeUnit.SECONDS)).isTrue();
                var result=new java.util.concurrent.atomic.AtomicReference<TcpConnectionManager.WriteEvidence>();
                assertThatCode(()->result.set(manager.sendFrame("002002000000000000000000".getBytes(StandardCharsets.US_ASCII),()->{
                    try{peer.setSoLinger(true,0);peer.close();Thread.sleep(30);}catch(Exception e){throw new IllegalStateException(e);}
                },()->{throw new AssertionError("reset socket cannot complete write");}))).doesNotThrowAnyException();
                var evidence=result.get();
                assertThat(evidence.state()).isEqualTo(WriteState.UNCERTAIN);
                assertThat(evidence.code()).isEqualTo("TCP_IO_UNCERTAIN");
            }
        }finally{release.countDown();}
    }
    @Test void unsupportedRoleAndInvalidBoundsFailClosed()throws Exception{
        try(var server=new ServerSocket(0)){
            for(var extra:List.<Map<String,Object>>of(Map.of("localRole","SERVER"),Map.of("maxFrameBytes",10000),Map.of("writerQueueCapacity",-1),Map.of("reconnectJitter",Double.NaN),Map.of("connectTimeoutMs",0)))
                assertThatThrownBy(()->new TcpConnectionManager(settings(server,extra),(body,at)->{},()->{})).isInstanceOf(IllegalArgumentException.class);
        }
    }
    @Test void dnsUsesTotalConnectDeadlineAndDoesNotQueueBlockedResolutions()throws Exception{
        var calls=new java.util.concurrent.atomic.AtomicInteger();var release=new CountDownLatch(1);
        TcpConnectionManager.AddressResolver resolver=host->{
            calls.incrementAndGet();
            // Mô phỏng resolver hệ điều hành bỏ qua interrupt: engine vẫn phải giới hạn tài nguyên.
            while(release.getCount()>0)try{release.await();}catch(InterruptedException ignored){}
            return InetAddress.getLoopbackAddress();
        };
        try(var server=new ServerSocket(0);var callers=Executors.newVirtualThreadPerTaskExecutor();
            var manager=new TcpConnectionManager(settings(server,Map.of("connectTimeoutMs",80,"reconnectInitialMs",30,"reconnectMaxMs",30,"reconnectJitter",0)),
                (body,at)->{},()->{},resolver)){
            try{
                long before=System.nanoTime();var attempt=callers.submit(()->manager.send(FIRST));
                Thread.sleep(250);
                assertThat(attempt.isDone()).as("DNS must return before caller exceeds total connect budget").isTrue();
                var evidence=attempt.get();
                assertThat(evidence.state()).isEqualTo(WriteState.NOT_SENT);
                assertThat(evidence.code()).isEqualTo("TCP_CONNECT_TIMEOUT");
                assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-before)).isLessThan(500);
                Thread.sleep(150);
                for(int i=0;i<10;i++)assertThat(manager.send(FIRST).state()).isEqualTo(WriteState.NOT_SENT);
                assertThat(calls.get()).as("stuck resolution has one worker and no future queue").isEqualTo(1);
                server.setSoTimeout(100);assertThatThrownBy(server::accept).isInstanceOf(SocketTimeoutException.class);
            }finally{release.countDown();}
        }
    }
    @Test void oldWriterFailureCannotCloseReconnectedSocket()throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var lost=new CountDownLatch(1);
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection();var writers=Executors.newVirtualThreadPerTaskExecutor()){
            server.setSoTimeout(2000);UUID version=UUID.randomUUID();
            manager.register(version,settings(server,Map.of("reconnectInitialMs",60,"reconnectMaxMs",60,"reconnectJitter",0)),(body,at)->{},lost::countDown);
            try(var first=server.accept()){
                var oldWrite=writers.submit(()->{
                    assertThatThrownBy(()->manager.send(version,"002002000000000000000000".getBytes(StandardCharsets.US_ASCII),()->{
                        entered.countDown();try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                    },()->{throw new AssertionError("old socket must fail");})).isInstanceOfSatisfying(RetailTransport.Failure.class,e->assertThat(e.notSent).isFalse());return null;
                });
                assertThat(entered.await(1,TimeUnit.SECONDS)).isTrue();first.close();assertThat(lost.await(1,TimeUnit.SECONDS)).isTrue();
                long before=System.nanoTime();
                try(var second=server.accept()){
                    assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-before)).isGreaterThanOrEqualTo(25);
                    second.setSoTimeout(100);assertThatThrownBy(()->second.getInputStream().read()).isInstanceOf(SocketTimeoutException.class);
                    release.countDown();oldWrite.get(1,TimeUnit.SECONDS);
                    manager.send(version,"002002000000000000000000".getBytes(StandardCharsets.US_ASCII),()->{},()->{});
                    assertThat(second.getInputStream().readNBytes(24)).isEqualTo("002002000000000000000000".getBytes(StandardCharsets.US_ASCII));
                }
            }
        }finally{release.countDown();}
    }
    @Test void oversizedFrameClosesBoundedly() throws Exception {
        var lost=new CountDownLatch(1);
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection()){
            manager.register(UUID.randomUUID(),settings(server,Map.of("maxFrameBytes",32)),(body,at)->{},lost::countDown);
            try(var socket=server.accept()){
                socket.getOutputStream().write("0033".getBytes(StandardCharsets.US_ASCII));
                assertThat(lost.await(600,TimeUnit.MILLISECONDS)).as("oversize rejected at header without waiting for body").isTrue();
                socket.setSoTimeout(500);assertThat(socket.getInputStream().read()).isEqualTo(-1);
            }
        }
    }
    @Test void partialFrameDeadlineIsAbsolute() throws Exception {
        var lost=new CountDownLatch(1);
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection()){
            manager.register(UUID.randomUUID(),settings(server,Map.of("readTimeoutMs",100)),(body,at)->{},lost::countDown);
            try(var socket=server.accept()){
                socket.getOutputStream().write('0');Thread.sleep(60);socket.getOutputStream().write('0');
                assertThat(lost.await(75,TimeUnit.MILLISECONDS)).as("deadline is not extended by the second byte").isTrue();
            }
        }
    }
    @Test void idleReadDeadlineKeepsLateBodiesObservableBeyondResponseTimeout()throws Exception{
        var received=new LinkedBlockingQueue<byte[]>();var lost=new CountDownLatch(1);
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection()){
            manager.register(UUID.randomUUID(),settings(server,Map.of("readTimeoutMs",80,"idleReadTimeoutMs",400,"responseTimeoutMs",50)),
                (body,at)->received.add(body),lost::countDown);
            try(var socket=server.accept()){
                // Deadline nghiệp vụ không được dùng để đóng socket hoặc bỏ phản hồi muộn.
                Thread.sleep(150);
                assertThatCode(()->socket.getOutputStream().write("002002000000000000000000".getBytes(StandardCharsets.US_ASCII))).doesNotThrowAnyException();
                assertThat(received.poll(300,TimeUnit.MILLISECONDS)).isEqualTo(FIRST);
                assertThat(lost.await(600,TimeUnit.MILLISECONDS)).as("idle socket still has a separate bounded deadline").isTrue();
            }
        }
    }
    @Test void completedFrameCallbackDoesNotConsumeNextReadDeadline()throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var received=new LinkedBlockingQueue<byte[]>();
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection()){
            manager.register(UUID.randomUUID(),settings(server,Map.of("readTimeoutMs",100)),(body,at)->{
                if(Arrays.equals(body,FIRST)){
                    entered.countDown();try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                }
                received.add(body);
            },()->{});
            try(var socket=server.accept()){
                socket.getOutputStream().write("002002000000000000000000".getBytes(StandardCharsets.US_ASCII));
                assertThat(entered.await(1,TimeUnit.SECONDS)).isTrue();Thread.sleep(150);release.countDown();
                assertThat(received.poll(1,TimeUnit.SECONDS)).isEqualTo(FIRST);
                socket.getOutputStream().write("002002100000000000000000".getBytes(StandardCharsets.US_ASCII));
                assertThat(received.poll(500,TimeUnit.MILLISECONDS)).isEqualTo(SECOND);
            }
        }finally{release.countDown();}
    }
    @Test void writerAdmissionWaitIsBoundedBeforeIntent() throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection();var writers=Executors.newVirtualThreadPerTaskExecutor()){
            UUID version=UUID.randomUUID();
            manager.register(version,settings(server,Map.of("writerWaitTimeoutMs",80,"writerQueueCapacity",1)),(body,at)->{},()->{});
            try(var socket=server.accept()){
                var first=writers.submit(()->{manager.send(version,"002002000000000000000000".getBytes(StandardCharsets.US_ASCII),()->{
                    entered.countDown();try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                },()->{});return null;});
                assertThat(entered.await(1,TimeUnit.SECONDS)).isTrue();
                var second=writers.submit(()->{
                    assertThatThrownBy(()->manager.send(version,"002002000000000000000000".getBytes(StandardCharsets.US_ASCII),()->{throw new AssertionError("intent must not start");},()->{}))
                        .isInstanceOfSatisfying(RetailTransport.Failure.class,e->{assertThat(e.notSent).isTrue();assertThat(e.code).isEqualTo("TCP_WRITER_BUSY");});return null;
                });
                try{Thread.sleep(200);assertThat(second.isDone()).as("queued writer finishes within admission deadline").isTrue();second.get();}finally{release.countDown();}first.get(1,TimeUnit.SECONDS);
            }
        }finally{release.countDown();}
    }
    private static Map<String,Object> settings(ServerSocket server,Map<String,Object> extra){
        var settings=new HashMap<String,Object>(extra);settings.putIfAbsent("host","127.0.0.1");settings.put("port",server.getLocalPort());return settings;
    }
}
