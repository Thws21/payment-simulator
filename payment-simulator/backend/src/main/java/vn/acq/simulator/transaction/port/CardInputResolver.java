package vn.acq.simulator.transaction.port;

import java.util.Map;
import java.util.UUID;

// Lifecycle chỉ nhận reference và snapshot đã che, không biết cách đọc PAN hay mã hóa dữ liệu thẻ.
public interface CardInputResolver {
    record Source(UUID profileId, Map<String,Object> snapshot) {}
    Source resolve(UUID user, UUID cardInputId, UUID terminalId);
}
