package vn.acq.simulator.terminal.dto;

import java.util.List;
import java.util.UUID;
import java.time.Instant;
import vn.acq.simulator.merchant.dto.MerchantSnapshot;

public record TerminalResponse(UUID id,String name,String terminalType,String tid,MerchantSnapshot merchant,
    String operatorName,String acceptorId,String mcc,String location,boolean active,boolean availableForNewTransactions,
    List<String> supportedTransactionTypes,Instant createdAt,Instant updatedAt) {}
