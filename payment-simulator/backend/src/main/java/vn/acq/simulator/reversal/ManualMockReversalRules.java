package vn.acq.simulator.reversal;

import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;
import vn.acq.simulator.common.exception.ApiException;
import vn.acq.simulator.transaction.port.ReversalRules;

@Component
public class ManualMockReversalRules implements ReversalRules {
    public Map<String,Object> eligibility(Map<String,Object> o,Map<String,Object> rules,boolean exists){
        String code=null,reason=null;
        if(exists){code="REVERSAL_EXISTS";reason="Giao dịch đã có Reversal; không tạo lần đảo khác";}
        else if("REVERSAL".equals(o.get("transaction_type"))){code="NOT_ORIGINAL";reason="Không đảo một Reversal";}
        else if(!"MOCK".equals(o.get("environment"))||!Boolean.TRUE.equals(rules.get("enabled"))||!Set.of("MOCK_JSON","ACQ_ISO8583_LAB_V1").contains(rules.get("connector"))){code="POLICY_UNAVAILABLE";reason="Chưa có policy Reversal tương thích";}
        else if(!"RESPONSE_RECEIVED".equals(o.get("delivery_status"))||!"APPROVED".equals(o.get("business_outcome"))||!"NONE".equals(o.get("review_status"))||o.get("timed_out_at")!=null||o.get("late_response_received_at")!=null){code="ORIGINAL_NEEDS_REVIEW";reason="Chỉ đảo giao dịch được chấp nhận đúng hạn và không có review";}
        else if(Instant.now().isAfter(((java.sql.Timestamp)o.get("accepted_at")).toInstant().plusSeconds(((Number)rules.getOrDefault("maxAgeSeconds",0)).longValue()))){code="REVERSAL_WINDOW_EXPIRED";reason="Đã quá cửa sổ 24 giờ của policy mock";}
        else if("CASH".equals(o.get("transaction_type"))&&!"NOT_DISPENSED".equals(o.get("cash_outcome"))){code="CASH_NOT_ELIGIBLE";reason="Cash chỉ được đảo sau khi ghi nhận không trả tiền";}
        return Map.of("allowed",code==null,"eligibility",code==null?"ALLOWED":"BLOCKED","reasonCode",code==null?"MOCK_POLICY_ALLOWED":code,
            "reason",reason==null?"Reversal toàn phần trong mock; ACK không xác nhận hoàn tiền":reason);
    }
    public String reason(Map<String,Object> original,String requested){
        String expected="CASH".equals(original.get("transaction_type"))?"CASH_NOT_DISPENSED":"USER_REQUEST";
        if(!expected.equals(requested))throw new ApiException(400,"INVALID_REVERSAL_REASON","Lý do không được policy mock cho phép: "+expected);
        return expected;
    }
}
