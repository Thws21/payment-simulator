package vn.acq.simulator.transaction.service;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.submission.dto.CommandReceipt;
import vn.acq.simulator.submission.service.*;
import vn.acq.simulator.transaction.dto.CashResultRequest;
import vn.acq.simulator.user.service.UserAccessService;
@Service
public class CashResultService {
    private final SubmissionService submissions;private final TransactionCommandAccess access;private final TransactionLifecycleService lifecycle;private final UserAccessService users;private final ReversalEligibilityService eligibility;
    public CashResultService(SubmissionService submissions,TransactionCommandAccess access,TransactionLifecycleService lifecycle,UserAccessService users,ReversalEligibilityService eligibility) {this.submissions=submissions;this.access=access;this.lifecycle=lifecycle;this.users=users;this.eligibility=eligibility;}
    @Transactional public CommandReceipt record(Actor actor,UUID id,String key,CashResultRequest request) {
        var original=access.readable(actor,id,false);if(!original.getRequestedBy().equals(actor.id()))throw new ApiException("CASH_RESULT_OWNER_REQUIRED");
        return submissions.execute(actor,key,new CanonicalCommand("RECORD_CASH_RESULT",id,Map.of("cashOutcome",request.cashOutcome())),()-> {
            users.lockActiveForCommand(actor.id());var t=access.readable(actor,id,true);boolean changed=lifecycle.recordCash(id,actor.id(),request.cashOutcome());
            var result=access.result(id);boolean allowed=eligibility.evaluate(t,access.processing(id),result,access.child(id)!=null).allowed();
            return new CommandReceipt(id,"RECORD_CASH_RESULT",Map.of("code",changed?"CASH_RESULT_RECORDED":"CASH_RESULT_ALREADY_RECORDED","businessOutcome",result.getBusinessOutcome(),"cashOutcome",result.getCashOutcome(),"reversalAllowed",allowed),false);
        });
    }
}
