package vn.acq.simulator.integration.napas;

import jakarta.annotation.PreDestroy;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.integration.napas.dto.*;
import vn.acq.simulator.integration.napas.transport.TcpSession;
import vn.acq.simulator.transaction.port.*;
import vn.acq.simulator.transaction.service.TransactionIsoSettings;

/** Một owner cho socket, sign-on và echo; mọi connect đều là thao tác tường minh. */
@Component
public class NapasConnectionManager implements TransactionTransport,AutoCloseable {
    public record ConnectionChanged(NapasConnectionView data) {}
    public record ConnectionLost(Instant occurredAt) {}
    public record InboundFrame(byte[] body,Instant observedAt) {
        public InboundFrame { body=body.clone(); }
        @Override public byte[] body() { return body.clone(); }
        @Override public String toString() { return "InboundFrame[redacted]"; }
    }
    private record Pending(IsoMessage request,long deadline) {}
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(NapasConnectionManager.class);
    private static final SendCallbacks NONE=new SendCallbacks() { public void beforeWrite() {}public void afterWrite() {} };
    private final Object mutex=new Object();
    private final NapasConnectionProperties properties;
    private final TransactionIsoSettings iso;
    private final Clock clock;
    private final ApplicationEventPublisher publisher;
    private final ControlAuditSink audit;
    private final NapasCodec codec=new NapasCodec();
    private final UUID runtimeId=UUID.randomUUID();
    private final ExecutorService operations=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("napas-v2-control").factory());
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("napas-v2-timer").factory());
    private final AtomicBoolean started=new AtomicBoolean();
    private String status="DISCONNECTED",lastError;
    private Instant connectedAt,disconnectedAt;
    private boolean signedOn,disconnecting,closed;
    private long sequence,nextEchoAt,generation;
    private int networkStan;
    private TcpSession session;
    private Pending pending;
    public NapasConnectionManager(NapasConnectionProperties properties,TransactionIsoSettings iso,Clock clock,ApplicationEventPublisher publisher,ControlAuditSink audit) {
        this.properties=properties;this.iso=iso;this.clock=clock;this.publisher=publisher;this.audit=audit;
        boolean configured=properties.valid();try { iso.requireConfigured(); } catch(RuntimeException error) { configured=false; }
        if(!configured) { status="CONFIGURATION_ERROR";lastError="NAPAS_CONFIGURATION_INVALID"; }
        timer.scheduleWithFixedDelay(this::tick,20,20,TimeUnit.MILLISECONDS);
    }
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if(started.compareAndSet(false,true) && properties.autoConnectOnStartup()) {
            try { connect(ControlActor.startup()); } catch(RuntimeException error) { LOG.warn("NAPAS startup connection was not accepted type={}",error.getClass().getSimpleName()); }
        }
    }
    public NapasConnectionView snapshot() { synchronized(mutex) { return view(); } }
    private boolean readyLocked() { return !closed && !disconnecting && "CONNECTED".equals(status) && signedOn && session!=null && session.open(); }
    public boolean ready() { synchronized(mutex) { return readyLocked(); } }
    private NapasConnectionView view() {
        boolean ready=readyLocked();String blocked=ready?null:disconnecting?"DISCONNECTING":"CONNECTED".equals(status)?"SIGNON_REQUIRED":lastError!=null?lastError:"TCP_DISCONNECTED";
        return new NapasConnectionView(status,properties.host(),properties.port(),properties.responseTimeoutMs(),iso.profile(),connectedAt,disconnectedAt,lastError,
            clock.instant(),signedOn,ready,blocked,runtimeId,Long.toString(sequence));
    }
    private NapasConnectionView changed() { sequence=Math.incrementExact(sequence);return view(); }
    private void publish(NapasConnectionView state) { safePublish(new ConnectionChanged(state)); }
    private void safePublish(Object event) {
        try { publisher.publishEvent(event); } catch(RuntimeException error) { LOG.warn("NAPAS event delivery failed type={}",error.getClass().getSimpleName()); }
    }
    public ConnectionCommandReceipt connect(ControlActor actor) { return control(actor,"CONNECT",this::requestConnect); }
    public ConnectionCommandReceipt disconnect(ControlActor actor) { return control(actor,"DISCONNECT",this::requestDisconnect); }
    private ConnectionCommandReceipt control(ControlActor actor,String action,java.util.function.Supplier<ConnectionCommandReceipt> operation) {
        Objects.requireNonNull(actor);audit.record(actor,action,"REQUESTED");
        try { var receipt=operation.get();auditOutcome(actor,action,receipt.code());return receipt; }
        catch(ApiException error) { auditOutcome(actor,action,error.code());throw error; }
    }
    private void auditOutcome(ControlActor actor,String action,String outcome) {
        try { audit.record(actor,action,outcome); } catch(RuntimeException error) { LOG.warn("NAPAS command outcome audit failed type={}",error.getClass().getSimpleName()); }
    }
    private ConnectionCommandReceipt requestConnect() {
        NapasConnectionView state;long expected;
        synchronized(mutex) {
            if(closed) throw new ApiException("ACQ_NOT_READY");
            if(disconnecting) throw new ApiException("NAPAS_CONTROL_BUSY");
            if("CONFIGURATION_ERROR".equals(status)) throw new ApiException("NAPAS_CONFIGURATION_INVALID");
            if(Set.of("CONNECTING","CONNECTED").contains(status)) return new ConnectionCommandReceipt("NAPAS_CONTROL_NO_CHANGE",view());
            status="CONNECTING";lastError=null;signedOn=false;pending=null;expected=++generation;state=changed();
        }
        publish(state);operations.execute(() -> open(expected));return new ConnectionCommandReceipt("NAPAS_CONNECT_REQUEST_ACCEPTED",state);
    }
    private void open(long expected) {
        TcpSession opened=null;
        try {
            opened=TcpSession.open(properties,clock,new TcpSession.Listener() {
                public void frame(TcpSession socket,byte[] body,Instant at) { receive(socket,body,at); }
                public void lost(TcpSession socket,String reason) { failed(socket,reason); }
            });
            NapasConnectionView state;Pending signon;
            synchronized(mutex) {
                if(closed || generation!=expected || !"CONNECTING".equals(status)) { opened.close();return; }
                session=opened;status="CONNECTED";connectedAt=clock.instant();signedOn=false;pending=signon=management("001");state=changed();
            }
            publish(state);opened.start();sendManagement(opened,signon);
        } catch(Exception error) {
            if(opened!=null) opened.close();NapasConnectionView state=null;
            synchronized(mutex) { if(!closed && generation==expected && "CONNECTING".equals(status)) { status="DISCONNECTED";disconnectedAt=clock.instant();lastError="TCP_CONNECT_FAILED";state=changed(); } }
            if(state!=null) publish(state);
        }
    }
    private ConnectionCommandReceipt requestDisconnect() {
        TcpSession old;NapasConnectionView state;
        synchronized(mutex) {
            if("CONNECTING".equals(status)) throw new ApiException("NAPAS_CONTROL_BUSY");
            if(disconnecting || session==null) return new ConnectionCommandReceipt("NAPAS_CONTROL_NO_CHANGE",view());
            disconnecting=true;signedOn=false;pending=null;old=session;state=changed();
        }
        publish(state);operations.execute(() -> { old.close();finishDisconnect(old,null); });
        return new ConnectionCommandReceipt("NAPAS_DISCONNECT_REQUEST_ACCEPTED",state);
    }
    private void failed(TcpSession socket,String reason) { socket.close();finishDisconnect(socket,reason); }
    private void finishDisconnect(TcpSession old,String error) {
        Instant lostAt;
        synchronized(mutex) {
            if(session!=old) return;
            session=null;pending=null;signedOn=false;disconnecting=true;status="DISCONNECTED";lastError=error;disconnectedAt=lostAt=clock.instant();
        }
        // Chưa mở generation mới trong lúc phân loại pending của socket vừa đóng.
        safePublish(new ConnectionLost(lostAt));
        NapasConnectionView state;synchronized(mutex) { disconnecting=false;state=changed(); }
        publish(state);
    }
    private Pending management(String code) {
        networkStan=networkStan%999999+1;
        String date=DateTimeFormatter.ofPattern("MMddHHmmss",Locale.ROOT).withZone(ZoneOffset.UTC).format(clock.instant());
        return new Pending(IsoMessage.text("0800",Map.of(7,date,11,String.format(Locale.ROOT,"%06d",networkStan),32,iso.acquirerId(),70,code),true),
            System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(properties.responseTimeoutMs()));
    }
    private void sendManagement(TcpSession socket,Pending request) {
        synchronized(mutex) { if(session!=socket || pending!=request || disconnecting || closed) return; }
        var evidence=socket.write(codec.encodeBody(request.request()),NONE);
        if(evidence.state()!=WriteState.WRITTEN) failed(socket,evidence.code());
    }
    private void tick() {
        TcpSession socket;Pending request=null;boolean expired=false;
        synchronized(mutex) {
            if(closed || disconnecting || session==null) return;socket=session;
            if(pending!=null && System.nanoTime()>=pending.deadline()) expired=true;
            else if(pending==null && signedOn && System.nanoTime()>=nextEchoAt) pending=request=management("301");
        }
        if(expired) failed(socket,"NETWORK_RESPONSE_TIMEOUT");
        else if(request!=null) { Pending next=request;operations.execute(() -> sendManagement(socket,next)); }
    }
    private void receive(TcpSession socket,byte[] body,Instant at) {
        synchronized(mutex) { if(closed || disconnecting || session!=socket) return; }
        boolean network=body.length>=4 && body[0]=='0' && body[1]=='8';
        if(!network) { safePublish(new InboundFrame(body,at));return; }
        Pending expected;synchronized(mutex) { expected=pending; }
        if(expected==null) return;
        IsoMessage response;
        try { response=codec.decodeBody(body); } catch(RuntimeException invalid) { mismatch(socket,expected);return; }
        boolean valid="0810".equals(response.mti()) && response.fields().keySet().equals(Set.of(7,11,32,39,70));
        for(int n:List.of(7,11,32,70)) valid&=Objects.equals(expected.request().text(n),response.text(n));
        if(!valid) { mismatch(socket,expected);return; }
        if(System.nanoTime()>=expected.deadline()) { failed(socket,"NETWORK_RESPONSE_TIMEOUT");return; }
        if(!"00".equals(response.text(39))) { failed(socket,"NETWORK_REJECTED");return; }
        NapasConnectionView state;
        synchronized(mutex) {
            if(session!=socket || pending!=expected || disconnecting || closed) return;
            pending=null;signedOn=true;lastError=null;nextEchoAt=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(properties.echoIntervalMs());state=changed();
        }
        publish(state);
    }
    private void mismatch(TcpSession socket,Pending expected) {
        NapasConnectionView state=null;synchronized(mutex) { if(session==socket && pending==expected) { lastError="NETWORK_RESPONSE_MISMATCH";state=changed(); } }
        if(state!=null) publish(state);
    }
    @Override public WriteEvidence send(PreparedMessage message,SendCallbacks callbacks) {
        byte[] body=message.body();
        if(body.length<4 || !Set.of("0200","0420").contains(new String(body,0,4,java.nio.charset.StandardCharsets.US_ASCII))) return new WriteEvidence(WriteState.NOT_SENT,0,"INVALID_FINANCIAL_MTI");
        TcpSession current;synchronized(mutex) { if(!readyLocked()) return new WriteEvidence(WriteState.NOT_SENT,0,"NOT_CONNECTED");current=session; }
        return current.write(body,new SendCallbacks() {
            public void beforeWrite() {
                synchronized(mutex) { if(session!=current || !readyLocked()) throw new IllegalStateException("STALE_CONNECTION"); }
                callbacks.beforeWrite();
                synchronized(mutex) { if(session!=current || !readyLocked()) throw new IllegalStateException("STALE_CONNECTION"); }
            }
            public void afterWrite() { callbacks.afterWrite(); }
        });
    }
    @PreDestroy @Override public void close() {
        TcpSession old;
        synchronized(mutex) { if(closed) return;closed=true;old=session;session=null;pending=null;signedOn=false;status="DISCONNECTED";disconnecting=false; }
        if(old!=null) old.close();timer.shutdownNow();operations.shutdownNow();
    }
}
