package vn.acq.simulator.napas.mock;



import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class MockWay4Connector {
    // Đây là phản hồi nghiệp vụ giả lập; không phải bản tin ISO và không mở kết nối WAY4.
    public Map<String,Object> approveRetail() {
        return Map.of("protocol","MOCK_JSON","businessOutcome","APPROVED","responseCode","MOCK_APPROVED");
    }
}
