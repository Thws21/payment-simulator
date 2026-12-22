package vn.acq.simulator.integration.iso8583.dto;

import java.util.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;

/** Proof nội bộ, không chứa raw PAN/track. Không gửi DTO này cho browser hoặc log. */
@JsonIgnoreType
public record RequestContext(UUID transactionId,String transactionType,String expectedMti,Map<Integer,String> echoes,String panProof) {
    public RequestContext { echoes=Map.copyOf(echoes); }
    @Override public String toString() { return "RequestContext[transactionId="+transactionId+",redacted]"; }
}
