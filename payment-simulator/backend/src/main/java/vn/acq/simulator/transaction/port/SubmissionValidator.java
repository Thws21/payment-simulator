package vn.acq.simulator.transaction.port;

import java.util.TreeMap;
import vn.acq.simulator.transaction.ExecutionService.Create;

// Mỗi nghiệp vụ cung cấp validator; lifecycle không cần import implementation của Retail/Cash.
public interface SubmissionValidator {
    boolean supports(Create request);
    TreeMap<String,Object> canonical(Create request);
}
