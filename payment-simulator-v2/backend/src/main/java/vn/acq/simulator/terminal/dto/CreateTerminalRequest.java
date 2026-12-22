package vn.acq.simulator.terminal.dto;

import java.util.UUID;
import vn.acq.simulator.common.api.*;

public record CreateTerminalRequest(String terminalType,String name,String tid,UUID merchantId,String operatorName,String acceptorId,String mcc,String location) {
    public CreateTerminalRequest {
        InputRules.matches(terminalType,"POS|ATM");name=InputRules.requiredText(name,200);
        InputRules.matches(tid,"[ -~]{8}");InputRules.matches(location,"[ -~]{1,40}");
        if("POS".equals(terminalType)) {
            if(merchantId==null || operatorName!=null || acceptorId!=null || mcc!=null) throw new ApiException("INVALID_REQUEST");
        } else {
            if(merchantId!=null) throw new ApiException("INVALID_REQUEST");
            operatorName=InputRules.requiredText(operatorName,200);InputRules.matches(acceptorId,"[ -~]{15}");InputRules.matches(mcc,"[0-9]{4}");
        }
    }
}
