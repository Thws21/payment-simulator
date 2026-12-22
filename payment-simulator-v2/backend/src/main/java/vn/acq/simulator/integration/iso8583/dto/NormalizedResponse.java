package vn.acq.simulator.integration.iso8583.dto;

import java.util.Map;
import vn.acq.simulator.transaction.dto.InquiryResult;
import vn.acq.simulator.transaction.port.ValidatedResponse.Outcome;

/** Không transport timestamp, message ID hoặc raw PAN/track trong canonical digest. */
public record NormalizedResponse(String mti,String responseCode,Outcome outcome,Map<String,String> fields,InquiryResult inquiry) {
    public NormalizedResponse { fields=Map.copyOf(fields); }
    @Override public String toString() { return "NormalizedResponse[redacted]"; }
}
