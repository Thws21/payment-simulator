package vn.acq.simulator.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.acq.simulator.transaction.service.TransactionIsoSettings;

@Configuration(proxyBeanMethods=false)
public class TransactionConfiguration {
    @Bean vn.acq.simulator.transaction.service.ReversalPolicy reversalPolicy() {return (original,processing,result,at)->true;}
    @Bean vn.acq.simulator.transaction.service.ReversalEligibilityService reversalEligibility(vn.acq.simulator.transaction.service.ReversalPolicy policy,java.time.Clock clock) {
        return new vn.acq.simulator.transaction.service.ReversalEligibilityService(policy,clock);
    }
    @Bean TransactionIsoSettings transactionIsoSettings(
        @Value("${acq.iso.profile:NAPAS_SIMULATOR_V1}") String profile,
        @Value("${acq.iso.acquirer-id:}") String acquirerId,
        @Value("${acq.napas.response-timeout-ms:5000}") int responseTimeoutMs) {
        return new TransactionIsoSettings(profile,acquirerId,responseTimeoutMs);
    }
}
