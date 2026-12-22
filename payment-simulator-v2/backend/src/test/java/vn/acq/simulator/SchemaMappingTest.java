package vn.acq.simulator;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import static org.assertj.core.api.Assertions.*;

class SchemaMappingTest {
    @Test void baselineHasExactlyApprovedTablesAndNoLegacyColumns() throws Exception {
        var input = getClass().getResourceAsStream("/db/v2-migration/V1__acq_v2_schema.sql");
        assertThat(input).as("Baseline v2 phải có migration độc lập").isNotNull();
        String ddl = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        var matches = Pattern.compile("CREATE TABLE ([a-z_]+)").matcher(ddl);
        var tables = new java.util.ArrayList<String>();
        while (matches.find()) tables.add(matches.group(1));
        assertThat(tables).containsExactlyInAnyOrder("users", "merchants", "terminals", "test_cards", "submissions",
            "transactions", "transaction_processing", "transaction_results", "send_attempts", "messages", "events",
            "transaction_reviews", "stan_counters");
        assertThat(ddl).doesNotContain("connection_instance_id", "payload_key_version", "original_execution_id", "CLOSED");
        assertThat(ddl).contains("UNIQUE (actor_id, idempotency_key)", "RESPONSE_APPLIED", "original_transaction_id uuid UNIQUE");
    }

    @Test void runtimeCannotFallBackToOldDatabase() throws Exception {
        var input = getClass().getResourceAsStream("/application.yml");
        assertThat(input).isNotNull();
        String config = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        assertThat(config).contains("${V2_DB_URL}", "classpath:db/v2-migration", "ddl-auto: validate", "open-in-view: false");
        assertThat(config).doesNotContain("jdbc:postgresql://localhost:55433/acq_simulator", "jwt-secret");
    }
}
