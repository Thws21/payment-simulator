package vn.acq.simulator.transaction.dto;

import java.time.Instant;
import java.util.UUID;

public record TransactionFilter(String transactionType,UUID terminalId,String deliveryStatus,Instant from,Instant to,String keyword,int page,int size) {}
