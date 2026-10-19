package vn.acq.simulator.transaction;

import vn.acq.simulator.common.exception.ApiException;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class IdempotencyService {
    private final ObjectMapper json;
    public IdempotencyService(ObjectMapper json) { this.json=json; }
    public String key(String raw) {
        try {
            UUID id=UUID.fromString(raw);
            if(!id.toString().equalsIgnoreCase(raw)) throw new IllegalArgumentException();
            return id.toString();
        } catch(Exception e) { throw new ApiException(400,"INVALID_IDEMPOTENCY_KEY","Khóa chống trùng phải là UUID"); }
    }
    // Hash dữ liệu client đã chuẩn hóa, không đưa cấu hình mặc định có thể thay đổi vào hash.
    public String hash(TreeMap<String,Object> data) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(data))); }
        catch(Exception e) { throw new IllegalStateException("Không thể tính dấu vân tay yêu cầu",e); }
    }
}
