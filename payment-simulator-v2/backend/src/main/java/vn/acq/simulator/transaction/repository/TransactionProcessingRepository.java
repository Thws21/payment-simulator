package vn.acq.simulator.transaction.repository;

import java.util.UUID;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.acq.simulator.transaction.entity.TransactionProcessing;

public interface TransactionProcessingRepository extends JpaRepository<TransactionProcessing, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from TransactionProcessing e where e.id = :id")
    Optional<TransactionProcessing> lockById(@Param("id") UUID id);
}
