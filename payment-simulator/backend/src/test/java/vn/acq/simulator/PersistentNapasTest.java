package vn.acq.simulator;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.napas.NapasCorrelation;
import vn.acq.simulator.napas.connection.PersistentNapasConnection;

class PersistentNapasTest {
    @Test void disconnectEvidenceCompletesBeforeAllowingANewSocket()throws Exception{
        var inCallback=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection()){
            UUID version=UUID.randomUUID();
            manager.register(version,Map.of("host","127.0.0.1","port",server.getLocalPort()),(body,at)->{},()->{
                inCallback.countDown();try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            });
            try(var first=server.accept()){first.close();}
            assertThat(inCallback.await(3,TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(()->manager.send(version,new byte[]{1},()->{throw new AssertionError("must not start");},()->{}))
                .isInstanceOfSatisfying(vn.acq.simulator.transaction.port.RetailTransport.Failure.class,e->assertThat(e.notSent).isTrue());
            release.countDown();
        }finally{release.countDown();}
    }
    @Test void reconnectDoesNotReplayAndWriteWatchdogClosesBlockedSocket()throws Exception{
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection();var peer=Executors.newSingleThreadExecutor()){
            UUID version=UUID.randomUUID();var lost=new CountDownLatch(1);var reconnected=new CountDownLatch(1);
            var sendNew=new CountDownLatch(1);var received=new LinkedBlockingQueue<byte[]>();
            manager.register(version,Map.of("host","127.0.0.1","port",server.getLocalPort(),"writeTimeoutMs",100,"readTimeoutMs",10000),
                (body,at)->received.add(body),lost::countDown);
            var request=NapasCodecTest.message(NapasCodecTest.vectors().get(0));
            var task=peer.submit(()->{
                try(var first=server.accept()){IsoFraming.readBody(first.getInputStream());}
                try(var second=server.accept()){
                    second.setSoTimeout(250);
                    assertThatThrownBy(()->second.getInputStream().read()).isInstanceOf(SocketTimeoutException.class);
                    reconnected.countDown();sendNew.await(5,TimeUnit.SECONDS);
                    // Không đọc payload để tạo ghi bị nghẽn và kiểm tra watchdog.
                    Thread.sleep(1500);
                }return null;
            });
            manager.send(version,new NapasCodec().encodeFrame(request),()->{},()->{});
            assertThat(lost.await(5,TimeUnit.SECONDS)).isTrue();assertThat(reconnected.await(5,TimeUnit.SECONDS)).isTrue();
            sendNew.countDown();long start=System.nanoTime();
            // Nhiều frame hợp lệ làm đầy TCP send buffer; payload quá cỡ nay bị chặn trước I/O.
            byte[] frame=new byte[10003];Arrays.fill(frame,(byte)'0');frame[0]='9';frame[1]='9';frame[2]='9';frame[3]='9';
            assertThatThrownBy(()->{for(int i=0;i<10000;i++)manager.send(version,frame,()->{},()->{});})
                .isInstanceOfSatisfying(vn.acq.simulator.transaction.port.RetailTransport.Failure.class,e->assertThat(e.notSent).isFalse());
            assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).isLessThan(2000);
            task.get(5,TimeUnit.SECONDS);
        }
    }
    @Test void sameSocketReceivesReorderedAndLateFramesWithoutKeepingPending()throws Exception{
        try(var server=new ServerSocket(0);var manager=new PersistentNapasConnection();var peer=Executors.newSingleThreadExecutor()){
            UUID version=UUID.randomUUID();var received=new LinkedBlockingQueue<IsoMessage>();
            manager.register(version,Map.of("host","127.0.0.1","port",server.getLocalPort()),
                (body,at)->received.add(new NapasCodec().decodeBody(body)),()->{});
            var request=NapasCodecTest.message(NapasCodecTest.vectors().get(0));
            var response=NapasCodecTest.message(NapasCodecTest.vectors().get(1));
            var secondFields=new TreeMap<>(response.fields());secondFields.put(11,new IsoMessage.Text("000002"));
            var second=new IsoMessage("0210",secondFields,true);
            var task=peer.submit(()->{try(var socket=server.accept()){
                socket.setSoTimeout(5000);
                for(int i=0;i<2;i++)assertThat(new NapasCodec().decodeBody(IsoFraming.readBody(socket.getInputStream()))).isEqualTo(request);
                socket.getOutputStream().write(new NapasCodec().encodeFrame(second));
                Thread.sleep(100);
                socket.getOutputStream().write(new NapasCodec().encodeFrame(response));
                // Giao dịch thứ ba vẫn dùng socket cũ sau khi đã nhận phản hồi muộn.
                IsoFraming.readBody(socket.getInputStream());socket.getOutputStream().write(new NapasCodec().encodeFrame(response));
            }return null;});
            for(int i=0;i<2;i++)manager.send(version,new NapasCodec().encodeFrame(request),()->{},()->{});
            assertThat(received.poll(5,TimeUnit.SECONDS)).isEqualTo(second);
            assertThat(received.poll(5,TimeUnit.SECONDS)).isEqualTo(response);
            manager.send(version,new NapasCodec().encodeFrame(request),()->{},()->{});
            assertThat(received.poll(5,TimeUnit.SECONDS)).isEqualTo(response);task.get(5,TimeUnit.SECONDS);
        }
    }
    @Test void durableVerificationChecksPanAndAllEchoesWithoutPersistingSecrets()throws Exception{
        var verifier=new NapasCorrelation("test-only-secret-at-least-32-bytes-long");
        var request=NapasCodecTest.message(NapasCodecTest.vectors().get(0));
        var response=NapasCodecTest.message(NapasCodecTest.vectors().get(1));
        var prepared=Map.<String,Object>of("verification",verifier.prepare(request));
        assertThat(prepared.toString()).doesNotContain(request.text(2),request.text(35));
        assertThat(verifier.validate(prepared,response).get("businessOutcome")).isEqualTo("APPROVED");
        for(int field:new int[]{2,4,11,37,41}){
            var fields=new TreeMap<>(response.fields());fields.put(field,new IsoMessage.Text("0".repeat(response.text(field).length())));
            assertThatThrownBy(()->verifier.validate(prepared,new IsoMessage("0210",fields,true))).isInstanceOf(RuntimeException.class);
        }
        var changed=new TreeMap<>(response.fields());changed.put(38,new IsoMessage.Text("LAB002"));
        assertThat(verifier.validate(prepared,new IsoMessage("0210",changed,true)).get("responseDigest"))
            .isNotEqualTo(verifier.validate(prepared,response).get("responseDigest"));
    }
}
