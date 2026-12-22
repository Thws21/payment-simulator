package vn.acq.simulator.terminal.repository;

import java.util.UUID;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.acq.simulator.terminal.entity.Terminal;

public interface TerminalRepository extends JpaRepository<Terminal, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Terminal> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Terminal e where e.id = :id")
    Optional<Terminal> lockById(@Param("id") UUID id);
}
