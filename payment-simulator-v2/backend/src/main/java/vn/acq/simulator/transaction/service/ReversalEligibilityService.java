package vn.acq.simulator.transaction.service;
import java.time.Clock;
import vn.acq.simulator.transaction.entity.*;
public final class ReversalEligibilityService {
    public record Decision(boolean allowed,String code,String reasonCode) {}
    private final ReversalPolicy policy;private final Clock clock;
    public ReversalEligibilityService(ReversalPolicy policy,Clock clock) {this.policy=policy;this.clock=clock;}
    public Decision evaluate(Transaction t,TransactionProcessing p,TransactionResult r,boolean childExists) {
        if(childExists)return new Decision(false,"REVERSAL_ALREADY_EXISTS",null);
        if(!java.util.Set.of("RETAIL","CASH").contains(t.getTransactionType()))return denied("UNSUPPORTED_TYPE");
        if("FAILED_NOT_SENT".equals(p.getDeliveryStatus()))return denied("NOT_SENT");
        if(!"NONE".equals(r.getReviewStatus()))return denied("REVIEW_BLOCKED");
        if(!TransactionActionRules.timelyApproved(p,r))return denied("NOT_TIMELY_APPROVED");
        if("CASH".equals(t.getTransactionType()) && !"NOT_DISPENSED".equals(r.getCashOutcome()))return denied("CASH_NOT_UNDISPENSED");
        if(!policy.verifiedFor(t,p,r,clock.instant()))return new Decision(false,"REVERSAL_POLICY_UNAVAILABLE",null);
        return new Decision(true,"REVERSAL_ELIGIBLE",null);
    }
    private Decision denied(String reason) {return new Decision(false,"REVERSAL_NOT_ALLOWED",reason);}
}
