package vn.acq.simulator.terminal.dto;

import java.util.UUID;
import vn.acq.simulator.common.api.InputRules;

public record UpdateTerminalRequest(String terminalType,String name,String tid,UUID merchantId,String operatorName,String acceptorId,String mcc,String location,Boolean active) {
    public UpdateTerminalRequest {
        if(terminalType!=null) InputRules.matches(terminalType,"POS|ATM");
        if(name!=null) name=InputRules.requiredText(name,200);
        if(tid!=null) InputRules.matches(tid,"[ -~]{8}");
        if(operatorName!=null) operatorName=InputRules.requiredText(operatorName,200);
        if(acceptorId!=null) InputRules.matches(acceptorId,"[ -~]{15}");
        if(mcc!=null) InputRules.matches(mcc,"[0-9]{4}");
        if(location!=null) InputRules.matches(location,"[ -~]{1,40}");
    }
}
