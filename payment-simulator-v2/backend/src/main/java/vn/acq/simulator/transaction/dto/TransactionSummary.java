package vn.acq.simulator.transaction.dto;

import java.util.UUID;
import java.time.Instant;
import vn.acq.simulator.common.security.UserSummary;

public record TransactionSummary(UUID transactionId,String transactionType,UserSummary requestedBy,Terminal terminal,
    String maskedPan,String amountMinor,String deliveryStatus,String businessOutcome,String cashOutcome,String reversalOutcome,
    String reviewStatus,String responseCode,Instant acceptedAt) {
    public record Terminal(UUID id,String name,String terminalType,String tid) {}
}
