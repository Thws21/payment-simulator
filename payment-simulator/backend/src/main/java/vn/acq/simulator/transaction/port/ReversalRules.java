package vn.acq.simulator.transaction.port;
import java.util.Map;
public interface ReversalRules {
    Map<String,Object> eligibility(Map<String,Object> original,Map<String,Object> rules,boolean alreadyRequested);
    String reason(Map<String,Object> original,String requested);
}
