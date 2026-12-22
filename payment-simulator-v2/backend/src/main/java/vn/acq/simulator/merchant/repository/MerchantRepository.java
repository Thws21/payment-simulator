package vn.acq.simulator.merchant.repository;

import java.util.UUID;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.acq.simulator.merchant.entity.Merchant;

public interface MerchantRepository extends JpaRepository<Merchant, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Merchant> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Merchant e where e.id = :id")
    Optional<Merchant> lockById(@Param("id") UUID id);
}
