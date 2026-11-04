package vn.acq.simulator.transaction;

import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;
import vn.acq.simulator.contract.BindingProfile;
import vn.acq.simulator.contract.ContractValidator;
import vn.acq.simulator.transaction.port.ExecutionTransport;

/** Chuẩn bị Retail đã được tiếp nhận; dùng port và DTO/map runtime hiện có. */
@Component
public final class RetailHandler {
    public static final String DEMONSTRATION="SOURCE_RETAIL_DEMONSTRATION_V1";
    public static final String EXTERNAL="SOURCE_RETAIL_EXTERNAL_V1";
    private final ExecutionTransport transport;
    private final BindingProfile binding;
    public RetailHandler(ExecutionTransport transport,BindingProfile binding){this.transport=transport;this.binding=binding;}
    public static boolean source(Map<?,?> settings){return Set.of(DEMONSTRATION,EXTERNAL).contains(settings.get("connector"));}
    public void validateRetailBinding(Map<String,Object> settings){validateRetailBinding(settings,binding);}
    private void validateRetailBinding(Map<String,Object> settings,BindingProfile binding){
        if(EXTERNAL.equals(settings.get("connector"))){
            if(new ContractValidator().validateContract(binding).readiness()!=ContractValidator.Readiness.READY)
                throw new IllegalStateException("INTEGRATION_CONTRACT_BLOCKED");
            // Ref đầy đủ chưa chứng minh runtime/peer; tuyệt đối không rơi xuống nhánh demo.
            throw new IllegalStateException("EXTERNAL_RUNTIME_UNVERIFIED");
        }
        if(!DEMONSTRATION.equals(settings.get("connector")))throw new IllegalArgumentException("SOURCE_RETAIL_SCOPE_REQUIRED");
        transport.validatePreparation(settings);
    }
    public Map<String,Object> prepareRetail(Map<String,Object> settings,Map<String,Object> execution,
            Map<String,Object> snapshot,long reference,Instant instant){
        return prepareRetail(settings,execution,snapshot,reference,instant,binding);
    }
    public Map<String,Object> prepareRetail(Map<String,Object> settings,Map<String,Object> execution,
            Map<String,Object> snapshot,long reference,Instant instant,BindingProfile binding){
        if(!"RETAIL".equals(execution.get("transaction_type"))||!"POS".equals(execution.get("terminal_type")))
            throw new IllegalArgumentException("RETAIL_POS_REQUIRED");
        validateRetailBinding(settings,binding);
        var amount=(Map<?,?>)snapshot.get("amount");var terminal=(Map<?,?>)snapshot.get("terminal");
        long minor=((Number)execution.get("amount_minor")).longValue();
        if(minor<1||minor>999_999_999_999L||!Long.toString(minor).equals(amount.get("minor"))
                ||!"VND".equals(execution.get("currency"))||!"VND".equals(amount.get("currency"))
                ||!"POS".equals(terminal.get("type")))throw new IllegalArgumentException("RETAIL_SNAPSHOT_MISMATCH");
        return transport.prepareExecution(settings,execution,snapshot,reference,instant);
    }
}
