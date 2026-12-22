package vn.acq.simulator.journal.repository;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.acq.simulator.journal.entity.SendAttempt;

public interface SendAttemptRepository extends JpaRepository<SendAttempt, UUID> {
    java.util.Optional<SendAttempt> findByTransactionId(UUID transactionId);
    java.util.List<SendAttempt> findByTransactionIdOrderByStartedAtAsc(UUID transactionId);
}
