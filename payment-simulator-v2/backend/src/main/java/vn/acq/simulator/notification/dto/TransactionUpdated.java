package vn.acq.simulator.notification.dto;
import java.time.Instant;
import java.util.UUID;
import vn.acq.simulator.transaction.dto.*;
/** Explicit WS projection; no journal, protocol proof, fingerprint or ciphertext. */
public record TransactionUpdated(String eventId,String type,Instant occurredAt,Data data) {
    public record Data(UUID transactionId,String transactionType,UUID originalTransactionId,UUID reversalTransactionId,String amountMinor,String maskedPan,
        String deliveryStatus,String businessOutcome,String cashOutcome,String reversalOutcome,String responseCode,String reviewStatus,InquiryResult resultData,
        Instant acceptedAt,Instant sendStartedAt,Instant responseDeadlineAt,Instant timedOutAt,Instant responseReceivedAt,TransactionView.Actions allowedActions) {}
    public static TransactionUpdated from(TransactionView view) {
        var at=view.timeline().isEmpty()?view.acceptedAt():view.timeline().getLast().occurredAt();
        return new TransactionUpdated(view.lastEventId(),"TRANSACTION_UPDATED",at,new Data(view.transactionId(),view.transactionType(),view.originalTransactionId(),view.reversalTransactionId(),view.amountMinor(),view.maskedPan(),
            view.deliveryStatus(),view.businessOutcome(),view.cashOutcome(),view.reversalOutcome(),view.responseCode(),view.reviewStatus(),view.resultData(),view.acceptedAt(),view.sendStartedAt(),view.responseDeadlineAt(),view.timedOutAt(),view.responseReceivedAt(),view.allowedActions()));
    }
}
