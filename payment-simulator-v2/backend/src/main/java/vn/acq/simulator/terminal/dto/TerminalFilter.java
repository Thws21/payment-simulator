package vn.acq.simulator.terminal.dto;

import java.util.UUID;

public record TerminalFilter(String terminalType,UUID merchantId,Boolean active,String keyword,String transactionType,String purpose,int page,int size) {}
