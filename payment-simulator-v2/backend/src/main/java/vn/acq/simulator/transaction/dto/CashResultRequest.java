package vn.acq.simulator.transaction.dto;
import vn.acq.simulator.common.api.InputRules;
public record CashResultRequest(String cashOutcome) {
    public CashResultRequest {InputRules.matches(cashOutcome,"FULL_DISPENSED|NOT_DISPENSED");}
}
