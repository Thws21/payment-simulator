package vn.acq.simulator.transaction.worker;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component
@ConditionalOnProperty(name="acq.worker.enabled",havingValue="true",matchIfMissing=true)
public final class WorkerRuntime {
    private final TransactionWorker worker;private final RecoveryService recovery;private final TimeoutWorker timeouts;
    private final AtomicBoolean started=new AtomicBoolean();private volatile boolean ready;
    private final java.util.concurrent.locks.ReentrantReadWriteLock gate=new java.util.concurrent.locks.ReentrantReadWriteLock(true);
    public WorkerRuntime(TransactionWorker worker,RecoveryService recovery,TimeoutWorker timeouts) {this.worker=worker;this.recovery=recovery;this.timeouts=timeouts;}
    @EventListener(ApplicationReadyEvent.class) public void start() {
        gate.writeLock().lock();try {if(started.compareAndSet(false,true)) {recovery.recover();ready=true;}}finally{gate.writeLock().unlock();}
    }
    private void whileReady(Runnable job) {gate.readLock().lock();try {if(ready)job.run();}finally{gate.readLock().unlock();}}
    @Scheduled(fixedDelay=100) public void dispatch() {whileReady(worker::processNext);}
    @Scheduled(fixedDelay=100) public void timeout() {whileReady(timeouts::sweep);}
    @PreDestroy public void stop() {gate.writeLock().lock();try {ready=false;}finally{gate.writeLock().unlock();}}
}
