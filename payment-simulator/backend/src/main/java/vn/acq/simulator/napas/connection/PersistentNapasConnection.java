package vn.acq.simulator.napas.connection;

import java.io.*;
import java.net.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;
import org.springframework.stereotype.Component;
import vn.acq.simulator.iso8583.IsoFraming;
import vn.acq.simulator.transaction.port.RetailTransport;

/** Một reader và writer tuần tự trên mỗi phiên bản kết nối; không giữ request chờ trong RAM. */
@Component
public class PersistentNapasConnection implements AutoCloseable {
    private final ConcurrentMap<UUID,Session> sessions=new ConcurrentHashMap<>();
    private final ScheduledExecutorService timers=Executors.newScheduledThreadPool(2);
    private final ExecutorService readers=Executors.newVirtualThreadPerTaskExecutor();
    private volatile boolean closed;

    public void register(UUID version,Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected){
        if(closed)return;
        sessions.computeIfAbsent(version,id->{
            var session=new Session(settings,receive,disconnected);
            readers.submit(()->{try{session.connection();}catch(IOException ignored){}});
            return session;
        });
    }
    public void send(UUID version,byte[] frame,Runnable starting,Runnable written)throws RetailTransport.Failure{
        Session session=sessions.get(version);
        if(session==null)throw new RetailTransport.Failure(true,"NAPAS_NOT_CONNECTED",null);
        session.send(frame,starting,written);
    }
    private final class Session {
        final Map<String,Object> settings;
        final BiConsumer<byte[],Instant> receive;
        final Runnable disconnected;
        final Object writer=new Object();
        Socket socket;
        long retryAt;
        int backoff=1;
        boolean reconnectScheduled;
        boolean disconnecting;
        Session(Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected){
            this.settings=Map.copyOf(settings);this.receive=receive;this.disconnected=disconnected;
        }
        int timeout(String name){return ((Number)settings.getOrDefault(name,3000)).intValue();}
        synchronized Socket connection()throws IOException{
            if(closed)throw new IOException("STOPPED");
            if(disconnecting)throw new IOException("DISCONNECT_IN_PROGRESS");
            if(socket!=null)return socket;
            if(System.nanoTime()<retryAt)throw new IOException("BACKOFF");
            Socket candidate=new Socket();
            try{
                candidate.connect(new InetSocketAddress(settings.get("host").toString(),((Number)settings.get("port")).intValue()),timeout("connectTimeoutMs"));
                candidate.setTcpNoDelay(true);candidate.setKeepAlive(true);
                socket=candidate;backoff=1;retryAt=0;
                readers.submit(()->read(candidate));return candidate;
            }catch(IOException e){closeSocket(candidate);scheduleReconnect();throw e;}
        }
        synchronized void scheduleReconnect(){
            if(closed||reconnectScheduled)return;
            int seconds=backoff;backoff=Math.min(30,backoff*2);retryAt=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
            reconnectScheduled=true;
            timers.schedule(()->{
                synchronized(this){reconnectScheduled=false;}
                try{connection();}catch(IOException ignored){/* Chỉ nối lại socket, không phát lại frame. */}
            },seconds,TimeUnit.SECONDS);
        }
        void read(Socket current){
            try{
                while(!closed){
                    byte[] body=IsoFraming.readBody(current.getInputStream());
                    // Ghi nhận lúc đọc đủ frame, không dùng thời điểm xử lý DB để phân loại muộn.
                    receive.accept(body,Instant.now());
                }
            }catch(vn.acq.simulator.iso8583.CodecException invalid){
                try{receive.accept(new byte[0],Instant.now());}finally{broken(current);}
            }catch(Exception ignored){broken(current);}
        }
        void broken(Socket current){
            synchronized(this){if(socket!=current)return;socket=null;disconnecting=true;closeSocket(current);}
            // Không mở socket thế hệ mới trước khi ghi trạng thái mất kết nối của thế hệ cũ.
            try{disconnected.run();}finally{
                synchronized(this){disconnecting=false;}
                scheduleReconnect();
            }
        }
        void send(byte[] frame,Runnable starting,Runnable written)throws RetailTransport.Failure{
            synchronized(writer){
                Socket current;
                try{current=connection();}catch(IOException e){throw new RetailTransport.Failure(true,"NAPAS_NOT_SENT",null);}
                try{starting.run();}catch(Exception e){throw new RetailTransport.Failure(true,"SEND_INTENT_FAILED",null);}
                // Watchdog đóng đúng socket của lần ghi này; không đóng nhầm socket reconnect.
                var watchdog=timers.schedule(()->broken(current),timeout("writeTimeoutMs"),TimeUnit.MILLISECONDS);
                try{current.getOutputStream().write(frame);current.getOutputStream().flush();}
                catch(IOException e){broken(current);throw new RetailTransport.Failure(false,"TCP_IO_UNCERTAIN",null);}
                finally{watchdog.cancel(false);}
                written.run();
            }
        }
        synchronized void stop(){closeSocket(socket);socket=null;}
    }
    private static void closeSocket(Socket socket){if(socket!=null)try{socket.close();}catch(IOException ignored){}}
    @Override @jakarta.annotation.PreDestroy public void close(){
        closed=true;sessions.values().forEach(Session::stop);timers.shutdownNow();readers.shutdownNow();
    }
}
