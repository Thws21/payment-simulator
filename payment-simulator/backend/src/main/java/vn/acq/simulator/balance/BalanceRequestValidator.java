package vn.acq.simulator.balance;
import java.util.TreeMap;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.*;
import vn.acq.simulator.transaction.port.SubmissionValidator;

@Component
public class BalanceRequestValidator implements SubmissionValidator {
    public boolean supports(ExecutionService.Create r){return "MOCK".equals(r.environment())&&"BALANCE_INQUIRY".equals(r.transactionType());}
    public TreeMap<String,Object> canonical(ExecutionService.Create r){return BusinessSubmission.canonical(r,true);}
}
