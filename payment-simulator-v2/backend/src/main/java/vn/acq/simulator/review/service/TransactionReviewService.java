package vn.acq.simulator.review.service;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.review.dto.*;
import vn.acq.simulator.transaction.service.*;
import vn.acq.simulator.user.service.UserAccessService;
@Service
public class TransactionReviewService {
    private final UserAccessService users;private final TransactionCommandAccess access;private final TransactionLifecycleService lifecycle;private final Clock clock;
    public TransactionReviewService(UserAccessService users,TransactionCommandAccess access,TransactionLifecycleService lifecycle,Clock clock) {this.users=users;this.access=access;this.lifecycle=lifecycle;this.clock=clock;}
    @Transactional public ReviewResponse add(Actor actor,UUID id,ReviewRequest request) {
        if(!users.requireActive(actor.id()).isAdmin())throw new ApiException("ACCESS_DENIED");
        var user=users.lockActiveForCommand(actor.id());access.readable(actor,id,true);return lifecycle.review(id,user,request,clock.instant());
    }
}
