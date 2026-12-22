package vn.acq.simulator.transaction.service;

import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.transaction.dto.TransactionSnapshot;

public record TransactionIsoSettings(String profile,String acquirerId,int responseTimeoutMs) {
    public TransactionSnapshot.Settings requireConfigured() {
        if(!"NAPAS_SIMULATOR_V1".equals(profile) || acquirerId==null || !acquirerId.matches("[0-9]{1,11}")
            || responseTimeoutMs<=0 || responseTimeoutMs>600000) throw new ApiException("ACQ_NOT_READY");
        return new TransactionSnapshot.Settings(profile,acquirerId,responseTimeoutMs);
    }
}
