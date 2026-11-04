package vn.acq.simulator.napas.connection;

import java.time.Instant;
import java.util.*;
import java.util.function.BiConsumer;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.port.RetailTransport;
import vn.acq.simulator.transport.NetworkSession;
import vn.acq.simulator.transport.TcpConnectionManager;
import vn.acq.simulator.contract.BindingProfile;

/** Registry theo connection version; engine chung giữ đúng một socket cho mỗi binding lab. */
@Component
public class PersistentNapasConnection implements AutoCloseable {
    private final Map<UUID,NetworkSession> sessions=new HashMap<>();
    private boolean closed;

    public synchronized void register(UUID version,Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected){
        if(closed)return;
        sessions.computeIfAbsent(version,id->{
            var session=NetworkSession.laboratory(settings,receive,disconnected);session.start();return session;
        });
    }
    public synchronized void registerDemonstration(UUID version,Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected,
            NetworkSession.DemonstrationPolicy policy,vn.acq.simulator.security.SecurityProvider security){
        if(closed)return;
        sessions.computeIfAbsent(version,id->{var session=NetworkSession.demonstration(settings,receive,disconnected,policy,security);session.start();return session;});
    }
    public void sendDemonstration(UUID version,byte[] frame,Runnable starting,Runnable written)throws RetailTransport.Failure{
        NetworkSession session;synchronized(this){session=sessions.get(version);}
        if(session==null)throw new RetailTransport.Failure(true,"NAPAS_NOT_CONNECTED",null);
        var evidence=session.sendDemonstrationFrame(frame,starting,written);
        if(evidence.state()!=TcpConnectionManager.WriteState.WRITTEN)throw new RetailTransport.Failure(evidence.notSent(),evidence.code(),null);
    }
    public synchronized TcpConnectionManager.WriteEvidence sendManagement(UUID version,vn.acq.simulator.iso8583.IsoMessage request){
        var session=sessions.get(version);if(session==null)throw new IllegalStateException("NAPAS_NOT_CONNECTED");return session.sendManagement(request);
    }
    public synchronized boolean demonstrationReady(UUID version){
        var session=sessions.get(version);return session!=null&&session.demonstrationReadiness().ready();
    }
    public void send(UUID version,byte[] frame,Runnable starting,Runnable written)throws RetailTransport.Failure{
        NetworkSession session;
        synchronized(this){session=sessions.get(version);}
        if(session==null)throw new RetailTransport.Failure(true,"NAPAS_NOT_CONNECTED",null);
        var evidence=session.sendLaboratoryFrame(frame,starting,written);
        if(evidence.state()!=TcpConnectionManager.WriteState.WRITTEN)
            throw new RetailTransport.Failure(evidence.notSent(),evidence.code(),null);
    }
    public synchronized NetworkSession.Readiness ready(UUID version,BindingProfile binding){
        var session=sessions.get(version);
        if(session==null)return new NetworkSession.Readiness(false,false,false,false,false,List.of("TCP_NOT_ESTABLISHED","EXTERNAL_RUNTIME_UNVERIFIED"));
        return session.ready(binding);
    }
    @Override @jakarta.annotation.PreDestroy public synchronized void close(){
        closed=true;sessions.values().forEach(NetworkSession::close);sessions.clear();
    }
}
