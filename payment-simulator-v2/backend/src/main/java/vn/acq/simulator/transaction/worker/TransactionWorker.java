package vn.acq.simulator.transaction.worker;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.acq.simulator.transaction.port.*;
import vn.acq.simulator.transaction.service.TransactionLifecycleService;
import vn.acq.simulator.integration.iso8583.NapasMessageAdapter;

/** Không outer transaction: commit beforeWrite trước I/O, không claim lại giao dịch đã có intent. */
@Component
public final class TransactionWorker {
    private final DispatchStore store;private final TransactionLifecycleService lifecycle;private final CardDataSource cards;
    private final NapasMessageAdapter iso;private final TransactionTransport transport;private final ConnectionReadiness readiness;private final Clock clock;
    private final AtomicBoolean processing=new AtomicBoolean();
    public TransactionWorker(DispatchStore store,TransactionLifecycleService lifecycle,CardDataSource cards,NapasMessageAdapter iso,TransactionTransport transport,ConnectionReadiness readiness,Clock clock) {
        this.store=store;this.lifecycle=lifecycle;this.cards=cards;this.iso=iso;this.transport=transport;this.readiness=readiness;this.clock=clock;
    }
    public void processNext() {
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Worker must run outside transaction");
        if(!readiness.ready() || !processing.compareAndSet(false,true))return;
        try {
            for(var id:store.accepted()) {
                var claimed=lifecycle.claim(id);if(claimed.isEmpty())continue;var token=claimed.get().dispatchToken();
                NapasMessageAdapter.PreparedExchange prepared;
                try {var data=store.load(id);prepared=iso.prepare(id,data.context(),cards.forCard(data.cardId()));}
                catch(RuntimeException failed) {lifecycle.preparationFailed(id,token);return;}
                var callbacks=new SendCallbacks() {
                    public void beforeWrite() {if(!lifecycle.beginSend(id,token,prepared.safeFields(),clock.instant(),prepared.context()))throw new IllegalStateException("Dispatch rejected");}
                    public void afterWrite() {lifecycle.written(id,token,clock.instant());}
                };
                TransactionTransport.WriteEvidence evidence;
                try {evidence=transport.send(prepared.message(),callbacks);}
                catch(RuntimeException uncertain) {lifecycle.sendFailed(id,token,TransactionLifecycleService.SendCertainty.UNCERTAIN,TransactionLifecycleService.TransportError.WRITE_FAILED,clock.instant());return;}
                if(evidence.state()!=TransactionTransport.WriteState.WRITTEN) {
                    // NOT_SENT trước callback vẫn phải có local terminal result, không để claim treo.
                    if(evidence.state()==TransactionTransport.WriteState.NOT_SENT && lifecycle.beginSend(id,token,prepared.safeFields(),clock.instant(),prepared.context())) { /* intent không ghi socket */ }
                    lifecycle.sendFailed(id,token,evidence.state()==TransactionTransport.WriteState.NOT_SENT?TransactionLifecycleService.SendCertainty.NOT_SENT:TransactionLifecycleService.SendCertainty.UNCERTAIN,
                        "WRITE_TIMEOUT".equals(evidence.code())?TransactionLifecycleService.TransportError.WRITE_TIMEOUT:TransactionLifecycleService.TransportError.WRITE_FAILED,clock.instant());
                }
                return;
            }
        } finally {processing.set(false);}
    }
}
