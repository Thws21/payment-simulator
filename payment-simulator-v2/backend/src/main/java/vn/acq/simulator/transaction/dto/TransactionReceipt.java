package vn.acq.simulator.transaction.dto;

import java.time.Instant;
import java.util.UUID;

public record TransactionReceipt(UUID transactionId,String transactionType,String amountMinor,String deliveryStatus,
    String businessOutcome,String cashOutcome,String reversalOutcome,String reviewStatus,Instant acceptedAt) {}
