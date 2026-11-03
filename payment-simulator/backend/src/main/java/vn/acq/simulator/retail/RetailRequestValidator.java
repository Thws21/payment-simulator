package vn.acq.simulator.retail;

import java.util.TreeMap;
import org.springframework.stereotype.Component;
import vn.acq.simulator.common.exception.ApiException;
import vn.acq.simulator.transaction.ExecutionService.Create;
import vn.acq.simulator.transaction.port.SubmissionValidator;

// Quy tắc Retail được tách khỏi phần lưu và quản lý vòng đời execution.
@Component
public class RetailRequestValidator implements SubmissionValidator {
    public boolean supports(Create request) { return "MOCK".equals(request.environment()) && "RETAIL".equals(request.transactionType()); }
    public TreeMap<String,Object> canonical(Create r) {
        if(r.mockScenario()!=null)throw new ApiException(400,"SCENARIO_NOT_SUPPORTED","Retail dùng profile hiện có, không nhận kịch bản nghiệp vụ mới");
        if(r.environment()==null || r.transactionType()==null || r.terminalId()==null)
            throw new ApiException(400,"INVALID_REQUEST","Thiếu dữ liệu bắt buộc");
        if((r.sourceProfileId()==null)==(r.cardInputId()==null))
            throw new ApiException(400,"AMBIGUOUS_CARD_SOURCE","Chọn đúng một nguồn: hồ sơ cũ hoặc cardInputId");
        if(r.cardInputId()!=null && r.sourceInputMethod()!=null)
            throw new ApiException(400,"AMBIGUOUS_CARD_SOURCE","Cách đọc thẻ được xác định bởi cardInputId");
        if(!"MOCK".equals(r.environment()) || !"RETAIL".equals(r.transactionType()))
            throw new ApiException(422,"SLICE_NOT_SUPPORTED","Slice 1 chỉ hỗ trợ Retail qua MOCK");
        String currency=r.currency()==null?"VND":r.currency();
        String input=r.sourceInputMethod()==null?"MANUAL":r.sourceInputMethod();
        if(!"VND".equals(currency) || !"MANUAL".equals(input))
            throw new ApiException(400,"INVALID_REQUEST","Slice 1 dùng VND và nhập tay");
        if(r.amountMinor()==null || !r.amountMinor().matches("^[1-9][0-9]{0,18}$"))
            throw new ApiException(400,"INVALID_AMOUNT","Số tiền phải là chuỗi số nguyên dương");
        try { Long.parseLong(r.amountMinor()); }
        catch(NumberFormatException e) { throw new ApiException(400,"AMOUNT_OUT_OF_RANGE","Số tiền vượt giới hạn bigint"); }
        String note=r.note()==null?null:r.note().strip();
        if(note!=null && note.length()>500) throw new ApiException(400,"INVALID_NOTE","Ghi chú tối đa 500 ký tự");
        TreeMap<String,Object> body=new TreeMap<>();
        body.put("environment",r.environment());body.put("transactionType",r.transactionType());
        if(r.cardInputId()!=null) body.put("cardInputId",r.cardInputId().toString());
        else {body.put("sourceProfileId",r.sourceProfileId().toString());body.put("sourceInputMethod",input);}
        body.put("terminalId",r.terminalId().toString());
        body.put("amountMinor",r.amountMinor());body.put("currency",currency);
        body.put("note",note);
        return body;
    }

}
