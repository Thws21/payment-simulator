package vn.acq.simulator.transaction.service;
import java.util.UUID;
import vn.acq.simulator.transaction.entity.*;
/** Cùng predicate cho API actions và command; review không tự mở lại trả tiền. */
public final class TransactionActionRules {
    private TransactionActionRules() {}
    public static boolean timelyApproved(TransactionProcessing p,TransactionResult r) {
        return "APPROVED".equals(r.getBusinessOutcome()) && "RESPONSE_RECEIVED".equals(p.getDeliveryStatus()) && "NONE".equals(r.getReviewStatus())
            && p.getTimedOutAt()==null && p.getResponseReceivedAt()!=null && p.getResponseDeadlineAt()!=null && p.getResponseReceivedAt().isBefore(p.getResponseDeadlineAt());
    }
    public static boolean canConfirmCash(Transaction t,TransactionProcessing p,TransactionResult r,UUID actor,boolean childExists) {
        return actor.equals(t.getRequestedBy()) && "CASH".equals(t.getTransactionType()) && timelyApproved(p,r) && "NOT_ATTEMPTED".equals(r.getCashOutcome()) && !childExists;
    }
}
