package vn.acq.simulator.transaction.worker;
import java.time.Clock;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.service.TransactionLifecycleService;
@Component
public final class TimeoutWorker {
    private final DispatchStore store;private final TransactionLifecycleService lifecycle;private final Clock clock;
    public TimeoutWorker(DispatchStore store,TransactionLifecycleService lifecycle,Clock clock) {this.store=store;this.lifecycle=lifecycle;this.clock=clock;}
    public void sweep() {var now=clock.instant();for(var id:store.due(now))lifecycle.timeout(id,now);}
}
