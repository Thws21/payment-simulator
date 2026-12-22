package vn.acq.simulator.transaction.dto;
import vn.acq.simulator.common.api.InputRules;
public record ReversalRequest(String reason) {
    public ReversalRequest {reason=InputRules.requiredText(reason,500);}
}
