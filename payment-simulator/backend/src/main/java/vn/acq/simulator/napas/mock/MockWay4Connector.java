package vn.acq.simulator.napas.mock;



import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class MockWay4Connector {
    public Map<String,Object> exchange(Map<String,Object> settings,Map<String,Object> prepared,Runnable written) throws vn.acq.simulator.transaction.port.RetailTransport.Failure {
        written.run();
        String type=java.util.Objects.toString(prepared.get("transactionType"),"RETAIL");
        String scenario=java.util.Objects.toString(prepared.get("scenario"),"APPROVED");
        if("LATE".equals(scenario)||"TIMEOUT".equals(scenario)){
            try{Thread.sleep(((Number)settings.getOrDefault("timeoutMs",300)).longValue()+150);}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new vn.acq.simulator.transaction.port.RetailTransport.Failure(false,"MOCK_INTERRUPTED",e);}
        }
        if("TIMEOUT".equals(scenario))throw new vn.acq.simulator.transaction.port.RetailTransport.Failure(false,"MOCK_RESPONSE_TIMEOUT",null);
        String outcome="DECLINED".equals(scenario)?"DECLINED":"UNKNOWN".equals(scenario)?"UNKNOWN":"APPROVED";
        String code="DECLINED".equals(outcome)?"MOCK_DECLINED":"UNKNOWN".equals(outcome)?"MOCK_UNKNOWN":"MOCK_APPROVED";
        var response=new java.util.LinkedHashMap<String,Object>();response.put("protocol","MOCK_JSON");response.put("responseCode",code);
        if("REVERSAL".equals(type))response.put("reversalOutcome","APPROVED".equals(outcome)?"ACKNOWLEDGED":"DECLINED".equals(outcome)?"REJECTED":"UNKNOWN");
        else response.put("businessOutcome",outcome);
        if("BALANCE_INQUIRY".equals(type))response.put("additionalAmounts",!"APPROVED".equals(outcome)?"0".repeat(40):switch(scenario){
            case "MALFORMED_BALANCE" -> "invalid";
            case "ZERO_BALANCE" -> "0002704C0000000000000001704C000000000000";
            case "OVERFLOW_BALANCE" -> "0002704CE000000000000001704C000300000000";
            default -> "0002704C0002500000000001704C000300000000";
        });
        return response;
    }
    // Đây là phản hồi nghiệp vụ giả lập; không phải bản tin ISO và không mở kết nối WAY4.
    public Map<String,Object> approveRetail() {
        return Map.of("protocol","MOCK_JSON","businessOutcome","APPROVED","responseCode","MOCK_APPROVED");
    }
}
