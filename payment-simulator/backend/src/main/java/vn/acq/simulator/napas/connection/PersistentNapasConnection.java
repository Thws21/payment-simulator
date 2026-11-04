package vn.acq.simulator.napas.connection;

import java.time.Instant;
import java.util.*;
import java.util.function.BiConsumer;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.port.RetailTransport;
import vn.acq.simulator.transport.TcpConnectionManager;

/** Registry theo connection version; engine chung giữ đúng một socket cho mỗi binding lab. */
@Component
public class PersistentNapasConnection implements AutoCloseable {
    private final Map<UUID,TcpConnectionManager> sessions=new HashMap<>();
    private boolean closed;

    public synchronized void register(UUID version,Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected){
        if(closed)return;
        sessions.computeIfAbsent(version,id->{
            var session=new TcpConnectionManager(settings,receive,disconnected);session.start();return session;
        });
    }
    public void send(UUID version,byte[] frame,Runnable starting,Runnable written)throws RetailTransport.Failure{
        TcpConnectionManager session;
        synchronized(this){session=sessions.get(version);}
        if(session==null)throw new RetailTransport.Failure(true,"NAPAS_NOT_CONNECTED",null);
        var evidence=session.sendFrame(frame,starting,written);
        if(evidence.state()!=TcpConnectionManager.WriteState.WRITTEN)
            throw new RetailTransport.Failure(evidence.notSent(),evidence.code(),null);
    }
    @Override @jakarta.annotation.PreDestroy public synchronized void close(){
        closed=true;sessions.values().forEach(TcpConnectionManager::close);sessions.clear();
    }
}
