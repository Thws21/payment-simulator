package vn.acq.simulator.integration.napas.repository;

import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.OptionalInt;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Một lệnh nguyên tử: không quay vòng STAN trong cùng ngày UTC. */
@Repository
public class StanCounterRepository {
    private final EntityManager entityManager;

    public StanCounterRepository(EntityManager entityManager) { this.entityManager = entityManager; }

    @Transactional
    public OptionalInt next(LocalDate utcDay) {
        if (utcDay == null) throw new IllegalArgumentException("UTC day is required");
        var values = entityManager.createNativeQuery("""
            INSERT INTO stan_counters(utc_day,last_value) VALUES (:day,1)
            ON CONFLICT (utc_day) DO UPDATE SET last_value=stan_counters.last_value+1
            WHERE stan_counters.last_value < 999999
            RETURNING last_value
            """).setParameter("day", utcDay).getResultList();
        return values.isEmpty() ? OptionalInt.empty() : OptionalInt.of(((Number)values.getFirst()).intValue());
    }
}
