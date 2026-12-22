package vn.acq.simulator.transaction.worker;
import java.time.Instant;
import java.util.*;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import vn.acq.simulator.integration.napas.NapasConnectionManager;
import vn.acq.simulator.integration.iso8583.*;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.journal.service.ExecutionJournalService.ParseFailure;
import vn.acq.simulator.transaction.service.TransactionLifecycleService;
@Component
public final class FinancialResponseReceiver {
    private final DispatchStore store;private final NapasMessageAdapter iso;private final TransactionLifecycleService lifecycle;private final InboundJournal journal;
    public FinancialResponseReceiver(DispatchStore store,NapasMessageAdapter iso,TransactionLifecycleService lifecycle,InboundJournal journal) {this.store=store;this.iso=iso;this.lifecycle=lifecycle;this.journal=journal;}
    @EventListener public void incoming(NapasConnectionManager.InboundFrame event) {receive(event.body(),event.observedAt());}
    public void receive(byte[] body,Instant at) {
        IsoMessage decoded;
        try {if(body==null || body.length>9995)throw new IllegalArgumentException();decoded=new NapasCodec().decodeLabInquiryResponse(body);}
        catch(RuntimeException invalid) {journal.invalid(null,Map.of(),at,ParseFailure.INVALID_FRAME);return;}
        var fields=new TreeMap<String,String>();decoded.fields().forEach((n,v)->{if(v instanceof IsoMessage.Text t)fields.put(n.toString(),t.value());});
        var contexts=store.match(decoded);if(contexts.size()!=1) {journal.invalid(decoded.mti(),fields,at,ParseFailure.UNMATCHED);return;}
        vn.acq.simulator.transaction.port.ValidatedResponse response;
        try {response=iso.receive(contexts.getFirst(),body);}
        catch(RuntimeException invalid) {journal.invalid(decoded.mti(),fields,at,ParseFailure.INVALID_CORRELATION);return;}
        lifecycle.apply(response.transactionId(),response,at);
    }
}
