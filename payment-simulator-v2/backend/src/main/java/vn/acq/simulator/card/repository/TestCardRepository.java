package vn.acq.simulator.card.repository;

import java.util.UUID;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.acq.simulator.card.entity.TestCard;

public interface TestCardRepository extends JpaRepository<TestCard, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<TestCard> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from TestCard e where e.id = :id")
    Optional<TestCard> lockById(@Param("id") UUID id);
}
