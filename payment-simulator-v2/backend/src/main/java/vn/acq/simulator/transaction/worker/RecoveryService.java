package vn.acq.simulator.transaction.worker;
import java.time.Clock;
import org.springframework.stereotype.Service;
import vn.acq.simulator.transaction.service.TransactionLifecycleService;
@Service
public final class RecoveryService {
    private final DispatchStore store;private final TransactionLifecycleService lifecycle;private final Clock clock;
    public RecoveryService(DispatchStore store,TransactionLifecycleService lifecycle,Clock clock) {this.store=store;this.lifecycle=lifecycle;this.clock=clock;}
    public void recover() {for(var id:store.recoverable())lifecycle.recover(id,clock.instant());}
}
