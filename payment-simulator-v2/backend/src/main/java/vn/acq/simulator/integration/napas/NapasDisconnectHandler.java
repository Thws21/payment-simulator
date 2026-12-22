package vn.acq.simulator.integration.napas;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.service.TransactionLifecycleService;

@Component
public class NapasDisconnectHandler {
    private final TransactionLifecycleService lifecycle;
    public NapasDisconnectHandler(TransactionLifecycleService lifecycle) { this.lifecycle=lifecycle; }
    @EventListener public void lost(NapasConnectionManager.ConnectionLost event) {
        for(var pending:lifecycle.pendingDispatches(event.occurredAt())) {
            // Mỗi parent một transaction; không giữ nhiều khóa giao dịch cùng lúc.
            lifecycle.sendFailed(pending.transactionId(),pending.dispatchToken(),TransactionLifecycleService.SendCertainty.UNCERTAIN,
                TransactionLifecycleService.TransportError.DISCONNECTED,event.occurredAt());
        }
    }
}
