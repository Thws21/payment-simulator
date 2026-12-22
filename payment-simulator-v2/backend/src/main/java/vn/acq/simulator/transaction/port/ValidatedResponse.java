package vn.acq.simulator.transaction.port;

import java.util.UUID;
import java.util.Map;
import vn.acq.simulator.transaction.dto.InquiryResult;

/** Adapter chỉ tạo sau kiểm tra toàn bộ echo/PAN proof/profile; không nhận từ API Web. */
public record ValidatedResponse(UUID transactionId,String stan,String rrn,String mti,String responseCode,Outcome outcome,
    InquiryResult inquiry,Map<String,String> safeFields,String fingerprint) {
    public enum Outcome { APPROVED,DECLINED,UNKNOWN,ACKNOWLEDGED,REJECTED }
    public ValidatedResponse {
        if(transactionId==null || stan==null || !stan.matches("[0-9]{6}") || rrn==null || !rrn.matches("[0-9]{12}")
                || !("0210".equals(mti)||"0430".equals(mti)) || responseCode==null || !responseCode.matches("[0-9]{2}")
                || outcome==null || fingerprint==null || !fingerprint.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid validated response");
        safeFields=safeFields==null?Map.of():Map.copyOf(safeFields);
    }
    @Override public String toString() { return "ValidatedResponse[transactionId="+transactionId+",redacted]"; }
}
