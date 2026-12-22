package vn.acq.simulator;

import org.junit.jupiter.api.Test;
import vn.acq.simulator.config.DatabaseSafetyGuard;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseSafetyGuardTest {
    @Test void acceptsOnlyExplicitV2Database() {
        assertDoesNotThrow(() -> DatabaseSafetyGuard.validate("jdbc:postgresql://localhost:5432/acq_simulator_v2", "acq_simulator_v2"));
        assertThrows(IllegalStateException.class, () -> DatabaseSafetyGuard.validate("jdbc:postgresql://localhost:5432/acq_simulator", "acq_simulator_v2"));
        assertThrows(IllegalStateException.class, () -> DatabaseSafetyGuard.validate("jdbc:postgresql://localhost:5432/acq_simulator", "acq_simulator"));
    }
    @Test void rejectsAmbiguousAndOverriddenDatabaseNames() {
        for (String url : new String[]{"jdbc:h2:mem:test", "jdbc:postgresql://localhost:5432/acq_simulator_v2?databaseName=old", "jdbc:postgresql://localhost:5432/acq_simulator_v2?currentSchema=public", "jdbc:postgresql:acq_simulator_v2", ""}) {
            assertThrows(IllegalStateException.class, () -> DatabaseSafetyGuard.validate(url, "acq_simulator_v2"));
        }
    }
    @Test void forbidsSeparateFlywayConnectionOverride() {
        assertThrows(IllegalStateException.class, () -> new DatabaseSafetyGuard().isolatedDatabaseMigration(
            "jdbc:postgresql://localhost:5432/acq_simulator_v2","acq_simulator_v2","jdbc:postgresql://localhost:5432/acq_simulator"));
    }
}
