package vn.acq.simulator.transport;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.LongConsumer;
import vn.acq.simulator.iso8583.CodecException;
import vn.acq.simulator.iso8583.IsoFraming;

/** Một binding lab, một reader/socket; chỉ reconnect kết nối, tuyệt đối không giữ frame để replay. */
public final class TcpConnectionManager implements AutoCloseable {
    public interface ConnectionEvents {
        default void established(long generation) {}
        default void received(long generation,byte[] body,Instant at) {}
        default void disconnected(long generation) {}
    }
    @FunctionalInterface public interface AddressResolver {
        InetAddress resolve(String host)throws UnknownHostException;
    }
    public enum WriteState { NOT_SENT, WRITTEN, UNCERTAIN }
    public record WriteEvidence(WriteState state,String code) {
        public boolean notSent(){return state==WriteState.NOT_SENT;}
    }
    private final String host;
    private final int port,connectTimeout,writeTimeout,readTimeout,idleReadTimeout,writerWaitTimeout,maxFrameBytes;
    private final long reconnectInitial,reconnectMax;
    private final double reconnectJitter;
    private final BiConsumer<byte[],Instant> receive;
    private final Runnable disconnected;
    private final AddressResolver addressResolver;
    private final ConnectionEvents events;
    // Không giữ hàng đợi DNS: resolver hệ điều hành kẹt chỉ chiếm tối đa một worker/binding.
    private final ExecutorService resolverExecutor=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
        new SynchronousQueue<>(),Thread.ofVirtual().name("acq-dns-",0).factory(),new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledExecutorService timers=Executors.newScheduledThreadPool(2);
    private final ExecutorService readers=Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore admission;
    private final ReentrantLock writer=new ReentrantLock(true);
    private Socket socket;
    private ScheduledFuture<?> reconnect;
    private long nextBackoff,retryAt;
    private long generation;
    private boolean disconnecting,closed;

    public TcpConnectionManager(Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected){
        this(settings,receive,disconnected,InetAddress::getByName);
    }
    public TcpConnectionManager(Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected,AddressResolver addressResolver){
        this(settings,receive,disconnected,addressResolver,new ConnectionEvents(){});
    }
    public TcpConnectionManager(Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected,
            AddressResolver addressResolver,ConnectionEvents events){
        if(!"CLIENT".equals(settings.getOrDefault("localRole","CLIENT")))throw new IllegalArgumentException("UNSUPPORTED_TCP_ROLE");
        host=(String)settings.get("host");
        if(host==null||host.isBlank())throw new IllegalArgumentException("INVALID_TCP_HOST");
        port=number(settings,"port",0,1,65535);
        connectTimeout=number(settings,"connectTimeoutMs",3000,1,Integer.MAX_VALUE);
        writeTimeout=number(settings,"writeTimeoutMs",3000,1,Integer.MAX_VALUE);
        // Hai deadline mạng riêng: readTimeoutMs ráp frame; idleReadTimeoutMs chờ byte đầu.
        // Mặc định 30 giây chỉ dành cho lab; responseTimeoutMs thuộc lifecycle, không đóng socket.
        readTimeout=number(settings,"readTimeoutMs",3000,1,Integer.MAX_VALUE);
        idleReadTimeout=number(settings,"idleReadTimeoutMs",30000,1,Integer.MAX_VALUE);
        writerWaitTimeout=number(settings,"writerWaitTimeoutMs",3000,1,Integer.MAX_VALUE);
        maxFrameBytes=number(settings,"maxFrameBytes",9999,20,9999);
        admission=new Semaphore(number(settings,"writerQueueCapacity",16,0,1024)+1,true);
        reconnectInitial=number(settings,"reconnectInitialMs",1000,1,Integer.MAX_VALUE);
        reconnectMax=number(settings,"reconnectMaxMs",30000,(int)reconnectInitial,Integer.MAX_VALUE);
        Object jitter=settings.getOrDefault("reconnectJitter",0.2);
        if(!(jitter instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()<0||n.doubleValue()>1)
            throw new IllegalArgumentException("INVALID_RECONNECT_JITTER");
        reconnectJitter=((Number)jitter).doubleValue();nextBackoff=reconnectInitial;
        this.receive=java.util.Objects.requireNonNull(receive);this.disconnected=java.util.Objects.requireNonNull(disconnected);
        this.addressResolver=java.util.Objects.requireNonNull(addressResolver);
        this.events=java.util.Objects.requireNonNull(events);
    }
    private static int number(Map<String,Object> settings,String key,int fallback,int min,int max){
        Object value=settings.getOrDefault(key,fallback);
        if(!(value instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()!=n.longValue()||n.longValue()<min||n.longValue()>max)
            throw new IllegalArgumentException("INVALID_TCP_SETTING");
        return ((Number)value).intValue();
    }
    public void start(){readers.submit(()->{try{connection();}catch(IOException ignored){}});}

    /** Nhận body từ codec; framing chỉ được thêm đúng một lần tại đây. */
    public WriteEvidence send(byte[] body){
        if(body==null||body.length<20||body.length>maxFrameBytes)return evidence(WriteState.NOT_SENT,"FRAME_LENGTH");
        return sendFrame(IsoFraming.encode(body),()->{},()->{});
    }
    /** Callback gắn intent quản lý phiên với chính socket sẽ ghi, trước byte đầu tiên. */
    public WriteEvidence send(byte[] body,LongConsumer starting){
        if(body==null||body.length<20||body.length>maxFrameBytes)return evidence(WriteState.NOT_SENT,"FRAME_LENGTH");
        return sendFrame(IsoFraming.encode(body),starting,()->{});
    }
    /** Cầu nối tương thích lifecycle hiện có, vốn đã chuẩn bị frame và persist intent trước ghi. */
    public WriteEvidence sendFrame(byte[] frame,Runnable starting,Runnable written){
        return sendFrame(frame,ignored->starting.run(),written);
    }
    private WriteEvidence sendFrame(byte[] frame,LongConsumer starting,Runnable written){
        if(frame==null||frame.length<24||frame.length>maxFrameBytes+4)return evidence(WriteState.NOT_SENT,"FRAME_LENGTH");
        try{
            int length=IsoFraming.length(java.util.Arrays.copyOf(frame,4));
            if(length!=frame.length-4||length>maxFrameBytes)return evidence(WriteState.NOT_SENT,"FRAME_LENGTH");
        }catch(CodecException invalid){return evidence(WriteState.NOT_SENT,"FRAME_LENGTH");}
        // Không xếp hàng vô hạn thread/frame; hàng đầy bị từ chối trước callback ghi intent.
        if(!admission.tryAcquire())return evidence(WriteState.NOT_SENT,"TCP_WRITER_BUSY");
        boolean locked=false;
        try{
            locked=writer.tryLock(writerWaitTimeout,TimeUnit.MILLISECONDS);
            if(!locked)return evidence(WriteState.NOT_SENT,"TCP_WRITER_BUSY");
            Socket current;
            try{current=connection();}catch(IOException unavailable){
                return evidence(WriteState.NOT_SENT,unavailable instanceof SocketTimeoutException?"TCP_CONNECT_TIMEOUT":"NAPAS_NOT_SENT");
            }
            byte[] immutableFrame=frame.clone();
            long currentGeneration;
            synchronized(this){currentGeneration=socket==current?generation:-1;}
            try{starting.accept(currentGeneration);}catch(Exception failed){return evidence(WriteState.NOT_SENT,"SEND_INTENT_FAILED");}
            var state=new AtomicInteger(0);
            ScheduledFuture<?> watchdog;
            try{
                watchdog=timers.schedule(()->{if(state.compareAndSet(0,2))broken(current);},writeTimeout,TimeUnit.MILLISECONDS);
            }catch(RejectedExecutionException stopped){return evidence(WriteState.NOT_SENT,"NAPAS_NOT_SENT");}
            try{
                current.getOutputStream().write(immutableFrame);current.getOutputStream().flush();
                if(!state.compareAndSet(0,1))return evidence(WriteState.UNCERTAIN,"TCP_IO_UNCERTAIN");
            }catch(IOException failed){
                state.set(2);
                try{broken(current);}catch(RuntimeException callbackFailed){/* Lỗi journal không thay bằng chứng I/O thành chưa gửi. */}
                return evidence(WriteState.UNCERTAIN,"TCP_IO_UNCERTAIN");
            }
            finally{watchdog.cancel(false);}
            // I/O đã hoàn tất: lỗi lưu evidence không bao giờ được hạ xuống NOT_SENT.
            try{written.run();}catch(Exception failed){return evidence(WriteState.UNCERTAIN,"WRITE_EVIDENCE_FAILED");}
            return evidence(WriteState.WRITTEN,"TCP_WRITTEN");
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();return evidence(WriteState.NOT_SENT,"TCP_WRITER_INTERRUPTED");}
        finally{if(locked)writer.unlock();admission.release();}
    }
    private static WriteEvidence evidence(WriteState state,String code){return new WriteEvidence(state,code);}

    private synchronized Socket connection()throws IOException{
        if(closed||disconnecting)throw new IOException("STOPPED_OR_DISCONNECTING");
        if(socket!=null)return socket;
        if(System.nanoTime()<retryAt)throw new IOException("BACKOFF");
        var candidate=new Socket();
        try{
            // DNS và TCP cùng dùng một ngân sách, không cộng thêm timeout mới sau resolve.
            long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(connectTimeout);
            var address=resolve(deadline);
            candidate.connect(new InetSocketAddress(address,port),remainingMillis(deadline));
            remainingMillis(deadline);
            candidate.setTcpNoDelay(true);candidate.setKeepAlive(true);
            socket=candidate;nextBackoff=reconnectInitial;retryAt=0;
            if(reconnect!=null){reconnect.cancel(false);reconnect=null;}
            long connectedGeneration=++generation;
            events.established(connectedGeneration);
            readers.submit(()->read(candidate,connectedGeneration));return candidate;
        }catch(IOException failure){closeSocket(candidate);scheduleReconnect();throw failure;}
    }
    private InetAddress resolve(long deadline)throws IOException{
        Future<InetAddress> resolution;
        try{resolution=resolverExecutor.submit(()->addressResolver.resolve(host));}
        catch(RejectedExecutionException busy){throw new IOException("DNS_BUSY");}
        try{
            long left=deadline-System.nanoTime();if(left<=0)throw new TimeoutException();
            var address=resolution.get(left,TimeUnit.NANOSECONDS);
            if(address==null)throw new IOException("DNS_UNRESOLVED");
            return address;
        }catch(TimeoutException timeout){resolution.cancel(true);throw new SocketTimeoutException("CONNECT_DEADLINE");}
        catch(InterruptedException interrupted){resolution.cancel(true);Thread.currentThread().interrupt();throw new IOException("CONNECT_INTERRUPTED");}
        catch(ExecutionException failure){throw new IOException("DNS_UNRESOLVED");}
    }
    private static int remainingMillis(long deadline)throws SocketTimeoutException{
        long left=deadline-System.nanoTime();if(left<=0)throw new SocketTimeoutException("CONNECT_DEADLINE");
        return (int)Math.min(Integer.MAX_VALUE,Math.max(1,(left+999999)/1000000));
    }
    private synchronized void scheduleReconnect(){
        if(closed||reconnect!=null)return;
        double factor=1+ThreadLocalRandom.current().nextDouble(-1,1)*reconnectJitter;
        long delay=Math.max(1,Math.min(reconnectMax,Math.round(nextBackoff*factor)));
        nextBackoff=Math.min(reconnectMax,nextBackoff*2);retryAt=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(delay);
        reconnect=timers.schedule(()->{
            synchronized(this){reconnect=null;}
            try{connection();}catch(IOException ignored){/* Không phát lại giao dịch gốc. */}
        },delay,TimeUnit.MILLISECONDS);
    }
    private void read(Socket current,long currentGeneration){
        var decoder=new FrameDecoder(maxFrameBytes);byte[] buffer=new byte[Math.min(4096,maxFrameBytes+4)];
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(idleReadTimeout);
        try{
            while(true){
                long left=deadline-System.nanoTime();if(left<=0)throw new SocketTimeoutException();
                current.setSoTimeout((int)Math.max(1,TimeUnit.NANOSECONDS.toMillis(left)));
                int count=current.getInputStream().read(buffer);if(count<0)throw new EOFException();
                boolean pending=decoder.hasPendingFrame();long now=System.nanoTime();
                if(now>=deadline)throw new SocketTimeoutException();
                Instant receivedAt=Instant.now();
                var frames=decoder.feed(ByteBuffer.wrap(buffer,0,count));
                for(byte[] body:frames){events.received(currentGeneration,body,receivedAt);receive.accept(body,receivedAt);}
                decoder.throwIfFailed();
                // Deadline tuyệt đối của frame đang dở không gia hạn theo từng byte nhỏ giọt.
                if(!decoder.hasPendingFrame())deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(idleReadTimeout);
                else if(!pending||!frames.isEmpty())deadline=now+TimeUnit.MILLISECONDS.toNanos(readTimeout);
            }
        }catch(CodecException invalid){
            try{var at=Instant.now();events.received(currentGeneration,new byte[0],at);receive.accept(new byte[0],at);}finally{broken(current);}
        }catch(Exception failed){broken(current);}
    }
    private void broken(Socket current){
        long brokenGeneration;
        synchronized(this){
            if(socket!=current)return;
            brokenGeneration=generation;
            socket=null;disconnecting=true;closeSocket(current);
        }
        // Callback thế hệ cũ phải hoàn tất trước khi cho phép tạo socket mới.
        try{events.disconnected(brokenGeneration);disconnected.run();}finally{
            synchronized(this){disconnecting=false;scheduleReconnect();}
        }
    }
    /** Lỗi từ thế hệ cũ không bao giờ đóng socket mới. */
    public void disconnect(long expectedGeneration){
        Socket current;
        synchronized(this){if(generation!=expectedGeneration)return;current=socket;}
        if(current!=null)broken(current);
    }
    private static void closeSocket(Socket current){if(current!=null)try{current.close();}catch(IOException ignored){}}
    @Override public synchronized void close(){
        if(socket!=null)events.disconnected(generation);
        closed=true;closeSocket(socket);socket=null;
        if(reconnect!=null)reconnect.cancel(false);
        timers.shutdownNow();readers.shutdownNow();resolverExecutor.shutdownNow();
    }
}
