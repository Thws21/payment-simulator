package vn.acq.simulator.merchant.dto;

import vn.acq.simulator.common.api.InputRules;

public record MerchantRequest(String mid,String name,String mcc,String location,Boolean active) {
    public MerchantRequest {
        if(mid!=null) InputRules.matches(mid,"[ -~]{1,15}");
        if(name!=null) name=InputRules.requiredText(name,200);
        if(mcc!=null) InputRules.matches(mcc,"[0-9]{4}");
        if(location!=null) InputRules.matches(location,"[ -~]{1,40}");
    }
}
