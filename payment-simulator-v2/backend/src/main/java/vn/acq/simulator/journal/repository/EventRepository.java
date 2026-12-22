package vn.acq.simulator.journal.repository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import vn.acq.simulator.journal.entity.Event;

public interface EventRepository extends Repository<Event, Long> {
    <S extends Event> S save(S entity);
    Optional<Event> findById(Long id);
    List<Event> findByTransactionIdOrderByIdAsc(UUID transactionId);
}
