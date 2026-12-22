package vn.acq.simulator.transaction.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import vn.acq.simulator.card.dto.TestCardReference;
import vn.acq.simulator.common.security.UserSummary;
import vn.acq.simulator.journal.dto.JournalView.*;

public record TransactionView(UUID transactionId,String transactionType,UserSummary requestedBy,TransactionSummary.Terminal terminal,
    TestCardReference testCard,String maskedPan,String amountMinor,UUID originalTransactionId,UUID reversalTransactionId,
    TransactionSnapshot transactionSnapshot,IsoContextView isoContext,String deliveryStatus,String businessOutcome,String cashOutcome,
    String reversalOutcome,String responseCode,UUID resultMessageId,InquiryResult resultData,String reviewStatus,
    Instant acceptedAt,Instant sendStartedAt,Instant responseDeadlineAt,Instant timedOutAt,Instant responseReceivedAt,
    Actions allowedActions,ReversalEligibility reversalEligibility,String lastEventId,List<TimelineEntry> timeline,
    List<MessageEntry> messages,List<ReviewEntry> reviews,List<AttemptEntry> sendAttempts) {
    public record Actions(boolean confirmCashResult,boolean requestReversal,boolean addReviewNote,boolean markReviewed) {}
    public record ReversalEligibility(boolean allowed,String reasonCode,String message) {}
}
