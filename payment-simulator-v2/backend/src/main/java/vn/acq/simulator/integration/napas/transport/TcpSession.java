package vn.acq.simulator.integration.napas.transport;

import java.io.IOException;
import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import vn.acq.simulator.integration.napas.NapasConnectionProperties;
import vn.acq.simulator.transaction.port.*;
import vn.acq.simulator.transaction.port.TransactionTransport.*;

/** Socket không blocking; reader/write selector riêng, không reconnect hoặc resend. */
public final class TcpSession implements AutoCloseable {
    public interface Listener { void frame(TcpSession session,byte[] body,Instant at);void lost(TcpSession session,String reason); }
    private final SocketChannel channel;
    private final Selector reads;
    private final NapasConnectionProperties settings;
    private final Clock clock;
    private final Listener listener;
    private final AtomicBoolean closed=new AtomicBoolean();
    private final ReentrantLock writes=new ReentrantLock();
    private TcpSession(SocketChannel channel,NapasConnectionProperties settings,Clock clock,Listener listener) throws IOException {
        this.channel=channel;this.settings=settings;this.clock=clock;this.listener=listener;reads=Selector.open();channel.register(reads,SelectionKey.OP_READ);
    }
    public static TcpSession open(NapasConnectionProperties settings,Clock clock,Listener listener) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(settings.connectTimeoutMs());
        InetAddress address;
        var dns=Executors.newVirtualThreadPerTaskExecutor();var lookup=dns.submit(() -> InetAddress.getByName(settings.host()));
        try { address=lookup.get(settings.connectTimeoutMs(),TimeUnit.MILLISECONDS); }
        finally { lookup.cancel(true);dns.shutdownNow(); }
        SocketChannel channel=SocketChannel.open();
        try(Selector connects=Selector.open()) {
            channel.configureBlocking(false);channel.socket().setTcpNoDelay(true);
            if(!channel.connect(new InetSocketAddress(address,settings.port()))) {
                channel.register(connects,SelectionKey.OP_CONNECT);
                while(!channel.finishConnect()) {
                    long left=deadline-System.nanoTime();if(left<=0) throw new SocketTimeoutException("CONNECT_TIMEOUT");
                    connects.select(Math.max(1,TimeUnit.NANOSECONDS.toMillis(left)));connects.selectedKeys().clear();
                }
            }
            return new TcpSession(channel,settings,clock,listener);
        } catch(Exception error) { channel.close();throw error; }
    }
    public void start() { Thread.ofVirtual().name("napas-v2-reader").start(this::readLoop); }
    public boolean open() { return !closed.get() && channel.isConnected(); }
    public WriteEvidence write(byte[] body,SendCallbacks callbacks) {
        final byte[] frame;
        try { frame=FrameDecoder.frame(body,settings.maxFrameBytes()); }
        catch(IllegalArgumentException invalid) { return new WriteEvidence(WriteState.NOT_SENT,0,"INVALID_FRAME"); }
        boolean locked=false,attempted=false;int count=0;
        try {
            locked=writes.tryLock(settings.writeTimeoutMs(),TimeUnit.MILLISECONDS);
            if(!locked) return new WriteEvidence(WriteState.NOT_SENT,0,"WRITE_QUEUE_TIMEOUT");
            if(!open()) return new WriteEvidence(WriteState.NOT_SENT,0,"NOT_CONNECTED");
            try { callbacks.beforeWrite(); } catch(RuntimeException error) { return new WriteEvidence(WriteState.NOT_SENT,0,"BEFORE_WRITE_FAILED"); }
            if(!open()) return new WriteEvidence(WriteState.NOT_SENT,0,"NOT_CONNECTED");
            long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(settings.writeTimeoutMs());ByteBuffer bytes=ByteBuffer.wrap(frame);
            try(Selector writable=Selector.open()) {
                channel.register(writable,SelectionKey.OP_WRITE);
                while(bytes.hasRemaining()) {
                    if(System.nanoTime()>=deadline) { fail("WRITE_TIMEOUT");return new WriteEvidence(attempted?WriteState.SENT_UNKNOWN:WriteState.NOT_SENT,count,"WRITE_TIMEOUT"); }
                    attempted=true;int written=channel.write(bytes);count+=written;
                    if(written==0) { long left=deadline-System.nanoTime();if(left>0) writable.select(Math.max(1,TimeUnit.NANOSECONDS.toMillis(left)));writable.selectedKeys().clear(); }
                }
            }
            try { callbacks.afterWrite(); } catch(RuntimeException error) { return new WriteEvidence(WriteState.WRITTEN,count,"AFTER_WRITE_FAILED"); }
            return new WriteEvidence(WriteState.WRITTEN,count,"WRITE_COMPLETED");
        } catch(InterruptedException error) { Thread.currentThread().interrupt();if(attempted) fail("WRITE_INTERRUPTED");return new WriteEvidence(attempted?WriteState.SENT_UNKNOWN:WriteState.NOT_SENT,count,"WRITE_INTERRUPTED"); }
        catch(IOException error) { fail("WRITE_FAILED");return new WriteEvidence(attempted?WriteState.SENT_UNKNOWN:WriteState.NOT_SENT,count,"WRITE_FAILED"); }
        finally { if(locked) writes.unlock(); }
    }
    private void readLoop() {
        var decoder=new FrameDecoder(settings.maxFrameBytes());ByteBuffer input=ByteBuffer.allocate(8192);long lastRead=System.nanoTime(),partialSince=0;
        try {
            while(open()) {
                reads.select(20);reads.selectedKeys().clear();input.clear();int count=channel.read(input);long now=System.nanoTime();
                if(count<0) { fail("TCP_DISCONNECTED");return; }
                if(count>0) {
                    lastRead=now;input.flip();var frames=decoder.feed(input);
                    for(byte[] body:frames) listener.frame(this,body,clock.instant());
                    decoder.throwIfFailed();
                    if(decoder.hasPendingFrame()) { if(partialSince==0 || !frames.isEmpty()) partialSince=now; } else partialSince=0;
                }
                if(partialSince!=0 && now-partialSince>=TimeUnit.MILLISECONDS.toNanos(settings.readTimeoutMs())) { fail("FRAME_READ_TIMEOUT");return; }
                if(now-lastRead>=TimeUnit.MILLISECONDS.toNanos(settings.idleReadTimeoutMs())) { fail("IDLE_READ_TIMEOUT");return; }
            }
        } catch(IllegalArgumentException error) { fail("INVALID_FRAME"); }
        catch(IOException error) { fail("TCP_DISCONNECTED"); }
        catch(RuntimeException error) { fail("INBOUND_HANDLER_FAILED"); }
    }
    private void fail(String reason) { if(closed.compareAndSet(false,true)) { dispose();listener.lost(this,reason); } }
    private void dispose() { try { channel.close(); } catch(IOException ignored) {}try { reads.close(); } catch(IOException ignored) {} }
    @Override public void close() { if(closed.compareAndSet(false,true)) dispose(); }
}
