package vn.acq.simulator.transaction;

import java.util.*;
import vn.acq.simulator.common.exception.ApiException;

/** Kiểm tra đầu vào JSON mock; không chứa quy tắc đóng gói ISO hoặc bảo mật thẻ. */
public final class MockSubmission {
    public static final Set<String> BASIC=Set.of("APPROVED","DECLINED","UNKNOWN","TIMEOUT","LATE");
    public static final Set<String> BALANCE=Set.of("APPROVED","DECLINED","UNKNOWN","TIMEOUT","LATE","MALFORMED_BALANCE","ZERO_BALANCE","OVERFLOW_BALANCE");
    public static String scenario(String value,Set<String> allowed){
        String result=value==null?"APPROVED":value;
        if(!allowed.contains(result))throw new ApiException(400,"INVALID_SCENARIO","Kịch bản không hỗ trợ cho nghiệp vụ này");
        return result;
    }
    public static TreeMap<String,Object> canonical(ExecutionService.Create r,boolean balance){
        if(r.terminalId()==null||(r.sourceProfileId()==null)==(r.cardInputId()==null))
            throw new ApiException(400,"INVALID_SOURCE","Nghiệp vụ JSON mock cần đúng một hồ sơ thử và terminal");
        if((r.currency()!=null&&!"VND".equals(r.currency()))||(r.sourceInputMethod()!=null&&!"MANUAL".equals(r.sourceInputMethod())))
            throw new ApiException(400,"INVALID_REQUEST","JSON mock V1 chỉ hỗ trợ VND và hồ sơ thử");
        if(balance){if(r.amountMinor()!=null)throw new ApiException(400,"BALANCE_AMOUNT_NOT_ALLOWED","Balance không nhận số tiền");}
        else if(r.amountMinor()==null||!r.amountMinor().matches("[1-9][0-9]{0,9}")||Long.parseLong(r.amountMinor())>9_999_999_999L)
            throw new ApiException(400,"INVALID_AMOUNT","Cash cần số tiền nguyên từ 1 đến 9.999.999.999 VND");
        String note=r.note()==null?null:r.note().strip();
        if(note!=null&&note.length()>500)throw new ApiException(400,"INVALID_NOTE","Ghi chú tối đa 500 ký tự");
        var body=new TreeMap<String,Object>();
        body.put("environment",r.environment());body.put("transactionType",r.transactionType());
        body.put("sourceProfileId",r.sourceProfileId()==null?null:r.sourceProfileId().toString());body.put("terminalId",r.terminalId().toString());
        if(r.cardInputId()!=null)body.put("cardInputId",r.cardInputId().toString());
        body.put("amountMinor",r.amountMinor());body.put("currency","VND");body.put("sourceInputMethod","MANUAL");
        body.put("note",note);body.put("mockScenario",scenario(r.mockScenario(),balance?BALANCE:BASIC));return body;
    }
    private MockSubmission(){}
}
