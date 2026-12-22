package vn.acq.simulator.integration.iso8583;

import java.util.*;
import org.springframework.stereotype.Component;
import vn.acq.simulator.integration.iso8583.codec.NapasCodec;
import vn.acq.simulator.integration.iso8583.dto.*;
import vn.acq.simulator.journal.service.SafeIsoFields;
import vn.acq.simulator.transaction.port.*;

/** Boundary cho worker: dựng wire từ snapshot, giữ proof trước I/O và decode/validate trước lifecycle.apply. */
@Component
public final class NapasMessageAdapter {
    public record PreparedExchange(PreparedMessage message,RequestContext context,Map<String,String> safeFields) {
        public PreparedExchange { safeFields=Map.copyOf(safeFields); }
        @Override public String toString() { return "PreparedExchange[redacted]"; }
    }
    private final NapasTransactionProfile profile;
    private final NapasResponseValidator validator;
    public NapasMessageAdapter(NapasTransactionProfile profile,NapasResponseValidator validator) { this.profile=profile;this.validator=validator; }
    public PreparedExchange prepare(UUID transactionId,TransactionWireContext context,CardWireData card) {
        var request=profile.build(context,card);byte[] body=new NapasCodec().encodeBody(request);
        if(body.length>9995)throw new IllegalArgumentException("NAPAS_REQUEST_TOO_LARGE");
        var fields=new TreeMap<String,String>();request.fields().keySet().forEach(n->fields.put(n.toString(),request.text(n)));
        return new PreparedExchange(new PreparedMessage(body),validator.prepare(transactionId,context.transactionType(),request),SafeIsoFields.redact(fields));
    }
    public ValidatedResponse receive(RequestContext context,byte[] body) {
        try {
            if(body==null || body.length>9995)throw new IllegalArgumentException();
            return validator.validate(context,new NapasCodec().decodeLabInquiryResponse(body));
        } catch(RuntimeException invalid) { throw new IllegalArgumentException("NAPAS_RESPONSE_INVALID"); }
    }
}
