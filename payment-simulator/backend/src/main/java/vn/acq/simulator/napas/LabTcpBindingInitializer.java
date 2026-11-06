package vn.acq.simulator.napas;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Chọn phiên bản lab theo môi trường chạy, không thay cấu hình bất biến của lịch sử. */
@Component
@DependsOnDatabaseInitialization
public class LabTcpBindingInitializer {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final String configuredVersion;
    public LabTcpBindingInitializer(JdbcTemplate db,TransactionTemplate tx,
            @Value("${acq.lab-connection-version-id:}") String configuredVersion){
        this.db=db;this.tx=tx;this.configuredVersion=configuredVersion;
    }
    @jakarta.annotation.PostConstruct
    public void initialize(){
        if(configuredVersion==null||configuredVersion.isBlank())return;
        UUID target=UUID.fromString(configuredVersion);
        if(!java.util.Set.of(UUID.fromString("60000000-0000-0000-0000-000000000012"),UUID.fromString("60000000-0000-0000-0000-000000000013")).contains(target))
            throw new IllegalArgumentException("LAB_TCP_STOCK_TARGET_REQUIRED");
        tx.executeWithoutResult(status->{
            var versions=db.queryForList("SELECT id FROM connection_versions WHERE id=? AND environment='MOCK' AND settings->>'connector'='ACQ_ISO8583_LAB_V1'",target);
            if(versions.size()!=1)throw new IllegalStateException("LAB_TCP_CONNECTION_REQUIRED");
            var bindings=db.queryForList("""
                SELECT b.transaction_type,b.connection_version_id FROM active_configuration_bindings b
                JOIN connection_versions c ON c.id=b.connection_version_id
                WHERE b.environment='MOCK' AND c.settings->>'connector'='ACQ_ISO8583_LAB_V1'
                AND b.connection_version_id IN ('60000000-0000-0000-0000-000000000012','60000000-0000-0000-0000-000000000013')
                AND b.connection_version_id<>? FOR UPDATE OF b
                """,target);
            for(var binding:bindings){
                db.update("""
                    INSERT INTO admin_audit_events(actor_id,entity_type,action,redacted_changes)
                    VALUES ('10000000-0000-0000-0000-000000000001','active_configuration_bindings','LAB_TCP_STARTUP_SELECTION',
                        jsonb_build_object('transactionType',?::text,'previousConnectionVersionId',?::text,'connectionVersionId',?::text))
                    """,binding.get("transaction_type"),binding.get("connection_version_id").toString(),target.toString());
                db.update("UPDATE active_configuration_bindings SET connection_version_id=?,updated_by='10000000-0000-0000-0000-000000000001',updated_at=now() WHERE environment='MOCK' AND transaction_type=?",target,binding.get("transaction_type"));
            }
        });
    }
}
