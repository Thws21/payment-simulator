package vn.acq.simulator.integration.iso8583.dto;

import java.util.*;
import vn.acq.simulator.transaction.dto.IsoContextView;
import vn.acq.simulator.terminal.dto.TerminalSnapshot;

/** Snapshot đã chốt tại acceptance; originalFields không chứa PAN/track hoặc dữ liệu bảo mật. */
public record TransactionWireContext(String transactionType,Long amountMinor,IsoContextView iso,TerminalSnapshot terminal,
        Map<Integer,String> originalFields,Map<Integer,String> originalResponseFields) {
    public TransactionWireContext {
        originalFields=copy(originalFields);originalResponseFields=copy(originalResponseFields);
    }
    private static Map<Integer,String> copy(Map<Integer,String> fields) {
        if(fields==null)return Map.of();
        if(!Collections.disjoint(fields.keySet(),Set.of(2,14,35,36,45,52,53,55,64,128))) throw new IllegalArgumentException("Secret in wire context");
        return Map.copyOf(fields);
    }
    @Override public String toString() { return "TransactionWireContext[redacted]"; }
}
