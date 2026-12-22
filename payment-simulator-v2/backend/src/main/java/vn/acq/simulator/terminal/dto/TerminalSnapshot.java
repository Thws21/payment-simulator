package vn.acq.simulator.terminal.dto;

import java.util.UUID;
import vn.acq.simulator.merchant.dto.MerchantSnapshot;

public record TerminalSnapshot(UUID terminalId,String terminalType,String name,String tid,MerchantSnapshot merchant,
    String operatorName,String acceptorId,String mcc,String location) {}
