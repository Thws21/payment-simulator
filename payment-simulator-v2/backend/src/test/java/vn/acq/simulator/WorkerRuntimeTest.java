package vn.acq.simulator;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import vn.acq.simulator.transaction.worker.*;
class WorkerRuntimeTest {
    @Test void recoveryRunsOnceBeforeDispatchAndStopDisablesWork() {
        var worker=mock(TransactionWorker.class);var recovery=mock(RecoveryService.class);var timeouts=mock(TimeoutWorker.class);var runtime=new WorkerRuntime(worker,recovery,timeouts);
        runtime.dispatch();runtime.timeout();verifyNoInteractions(worker,timeouts);runtime.start();runtime.start();verify(recovery,times(1)).recover();
        runtime.dispatch();runtime.timeout();verify(worker).processNext();verify(timeouts).sweep();runtime.stop();runtime.dispatch();runtime.timeout();verifyNoMoreInteractions(worker,timeouts);
    }
    @Test void stopWaitsForInFlightDatabaseWorkBeforeReturning() throws Exception {
        var worker=mock(TransactionWorker.class);var runtime=new WorkerRuntime(worker,mock(RecoveryService.class),mock(TimeoutWorker.class));
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var stopEntered=new CountDownLatch(1);var stopped=new CountDownLatch(1);
        doAnswer(call->{entered.countDown();assertTrue(release.await(5,TimeUnit.SECONDS));return null;}).when(worker).processNext();runtime.start();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var job=pool.submit(runtime::dispatch);assertTrue(entered.await(5,TimeUnit.SECONDS));
            var stop=pool.submit(()->{stopEntered.countDown();runtime.stop();stopped.countDown();});assertTrue(stopEntered.await(5,TimeUnit.SECONDS));
            try {assertFalse(stopped.await(100,TimeUnit.MILLISECONDS));}finally{release.countDown();}
            job.get(5,TimeUnit.SECONDS);stop.get(5,TimeUnit.SECONDS);runtime.dispatch();verify(worker,times(1)).processNext();
        } finally {release.countDown();}
    }
}
