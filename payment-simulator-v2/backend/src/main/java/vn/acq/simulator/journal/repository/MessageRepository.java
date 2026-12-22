package vn.acq.simulator.journal.repository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import vn.acq.simulator.journal.entity.Message;

public interface MessageRepository extends Repository<Message, UUID> {
    <S extends Message> S save(S entity);
    Optional<Message> findById(UUID id);
    List<Message> findByTransactionIdOrderByRecordedAtAscIdAsc(UUID transactionId);
}
