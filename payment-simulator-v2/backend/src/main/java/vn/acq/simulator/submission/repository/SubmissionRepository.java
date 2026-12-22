package vn.acq.simulator.submission.repository;

import java.util.UUID;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import vn.acq.simulator.submission.entity.Submission;

public interface SubmissionRepository extends Repository<Submission, UUID> {
    <S extends Submission> S save(S entity);
    Optional<Submission> findById(UUID id);
    Optional<Submission> findByActorIdAndIdempotencyKey(UUID actorId, UUID idempotencyKey);
}
