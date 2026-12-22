package vn.acq.simulator.submission.dto;

import java.util.UUID;
import java.util.Map;

public record CommandReceipt(UUID transactionId,String commandType,Map<String,Object> resultSnapshot,boolean replayed) {
    public CommandReceipt { resultSnapshot=Map.copyOf(resultSnapshot); }
}
