package vn.acq.simulator.submission.service;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.submission.dto.CommandReceipt;
import vn.acq.simulator.submission.entity.Submission;
import vn.acq.simulator.submission.repository.SubmissionRepository;
import vn.acq.simulator.user.service.UserAccessService;

@Service
public class SubmissionService {
    public record ResolvedSubmission(String commandType,UUID transactionId) {}
    private final SubmissionRepository submissions;
    private final EntityManager em;
    private final UserAccessService users;
    private final Clock clock;
    public SubmissionService(SubmissionRepository submissions,EntityManager em,UserAccessService users,Clock clock) {
        this.submissions=submissions;this.em=em;this.users=users;this.clock=clock;
    }
    public static UUID parseKey(String key) {
        if(key==null || !key.matches("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")) throw new ApiException("INVALID_REQUEST");
        return UUID.fromString(key);
    }
    @Transactional
    public CommandReceipt execute(Actor actor,String key,CanonicalCommand command,Supplier<CommandReceipt> action) {
        UUID parsed=parseKey(key);
        em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(:key)").setParameter("key",CanonicalCommand.lockKey(actor.id(),parsed)).getSingleResult();
        users.requireActive(actor.id());
        var old=submissions.findByActorIdAndIdempotencyKey(actor.id(),parsed);
        if(old.isPresent()) {
            Submission receipt=old.get();
            if(!receipt.getRequestHash().equals(command.requestHash())) throw new ApiException("IDEMPOTENCY_CONFLICT");
            return new CommandReceipt(receipt.getTransactionId(),receipt.getCommandType(),receipt.getResultSnapshot(),true);
        }
        CommandReceipt result=action.get();
        if(!result.commandType().equals(command.commandType()) || result.replayed()) throw new IllegalArgumentException("Invalid new receipt");
        Submission receipt=new Submission();receipt.setActorId(actor.id());receipt.setIdempotencyKey(parsed);receipt.setCommandType(command.commandType());
        receipt.setRequestHash(command.requestHash());receipt.setTransactionId(result.transactionId());receipt.setResultSnapshot(result.resultSnapshot());receipt.setCreatedAt(clock.instant());
        submissions.save(receipt);
        return result;
    }
    @Transactional(readOnly=true)
    public ResolvedSubmission resolve(Actor actor,String key) {
        users.requireActive(actor.id());var receipt=submissions.findByActorIdAndIdempotencyKey(actor.id(),parseKey(key))
            .orElseThrow(() -> new ApiException("SUBMISSION_NOT_FOUND_YET"));
        return new ResolvedSubmission(receipt.getCommandType(),receipt.getTransactionId());
    }
}
