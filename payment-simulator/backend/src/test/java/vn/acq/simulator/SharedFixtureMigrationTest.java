package vn.acq.simulator;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
class SharedFixtureMigrationTest {
    @Container static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test void upgradeFromV6KeepsIdentifiersLinksAndHistoricalSnapshot() {
        // Tạo database ở đúng trạng thái V6, giống máy local trước khi đổi tên danh mục.
        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .target("6").load().migrate();
        var db = new JdbcTemplate(new DriverManagerDataSource(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
        UUID execution = UUID.randomUUID();
        db.update("""
            INSERT INTO transaction_executions(id,environment,transaction_type,requested_by,idempotency_key,
                request_hash,source_profile_id,terminal_id,terminal_type,connection_version_id,
                message_template_version_id,amount_minor,currency,request_snapshot,business_outcome)
            SELECT ?,'MOCK','RETAIL','10000000-0000-0000-0000-000000000002','before-fixture-rename',
                repeat('a',64),p.id,t.id,'POS','60000000-0000-0000-0000-000000000001',
                '70000000-0000-0000-0000-000000000001',150000,'VND',
                jsonb_build_object('source',jsonb_build_object('profileCode',p.code,'displayName',p.display_name),
                    'terminal',jsonb_build_object('code',t.code)), 'NOT_EVALUATED'
            FROM test_profiles p CROSS JOIN terminals t
            WHERE p.code='RETAIL-V1-C01' AND t.code='RETAIL-V1-P01'
            """, execution);
        String snapshot = db.queryForObject(
            "SELECT request_snapshot::text FROM transaction_executions WHERE id=?", String.class, execution);
        assertThat(snapshot).contains("RETAIL-V1-C01", "Nguồn thử Retail 01");

        // Nâng lên V7 phải đổi danh mục hiện tại, không tạo lại ID hoặc viết lại bằng chứng cũ.
        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .target("15").load().migrate();
        db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000006' WHERE environment='MOCK' AND transaction_type='RETAIL'");
        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()).load().migrate();
        assertThat(db.queryForObject("SELECT connection_version_id FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL'",UUID.class)).isEqualTo(UUID.fromString("60000000-0000-0000-0000-000000000006"));
        assertThat(db.queryForObject("SELECT count(*) FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type IN ('CASH','BALANCE_INQUIRY') AND connection_version_id='60000000-0000-0000-0000-000000000012'",Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT settings->>'connector' FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000001'",String.class)).isEqualTo("MOCK_JSON");
        var profile = db.queryForMap("SELECT id,display_name,credential_ref FROM test_profiles WHERE code='PAYMENT-V1-C01'");
        assertThat(profile.get("id")).isEqualTo(UUID.fromString("20000000-0000-0000-0000-000000000101"));
        assertThat(profile.get("display_name")).isEqualTo("Thẻ thử nghiệm 01");
        assertThat(profile.get("credential_ref")).isEqualTo("mock-payment:v1:card-01");
        assertThat(db.queryForObject("SELECT request_snapshot::text FROM transaction_executions WHERE id=?",
            String.class, execution)).isEqualTo(snapshot);
        assertThat(db.queryForObject("""
            SELECT count(*) FROM transaction_executions e
            JOIN test_profiles p ON p.id=e.source_profile_id
            JOIN terminals t ON t.id=e.terminal_id
            JOIN merchants m ON m.id=t.merchant_id
            JOIN merchant_settlement_accounts a ON a.merchant_id=m.id
            WHERE e.id=? AND p.code='PAYMENT-V1-C01' AND t.code='PAYMENT-V1-P01'
                AND m.code='PAYMENT-V1-M01' AND a.code='PAYMENT-V1-A01'
            """, Integer.class, execution)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT defaults->>'datasetCode' FROM terminals WHERE code='PAYMENT-V1-P01'",
            String.class)).isEqualTo("PAYMENT-V1");
        assertThat(db.queryForObject("SELECT count(*) FROM test_profiles WHERE code LIKE 'RETAIL-V1-%'",
            Integer.class)).isZero();
    }
}
