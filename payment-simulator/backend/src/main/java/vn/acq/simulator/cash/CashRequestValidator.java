package vn.acq.simulator.cash;
import java.util.TreeMap;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.*;
import vn.acq.simulator.transaction.port.SubmissionValidator;

@Component
public class CashRequestValidator implements SubmissionValidator {
    public boolean supports(ExecutionService.Create r){return "MOCK".equals(r.environment())&&"CASH".equals(r.transactionType());}
    public TreeMap<String,Object> canonical(ExecutionService.Create r){return BusinessSubmission.canonical(r,false);}
}
