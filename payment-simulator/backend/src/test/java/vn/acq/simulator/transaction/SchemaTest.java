package vn.acq.simulator.transaction;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties="acq.worker-enabled=false")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class SchemaTest {
    @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);
        r.add("spring.datasource.username",postgres::getUsername);
        r.add("spring.datasource.password",postgres::getPassword);
        r.add("acq.jwt-secret",()->"schema-test-only-secret-at-least-32-bytes");
        r.add("acq.bootstrap-password",()->"SchemaOnly123!");
    }
    @Autowired JdbcTemplate db;
    @Autowired ExecutionService service;
    @Autowired vn.acq.simulator.cardinput.CardInputService cards;
    @Autowired ExecutionRepository repository;
    @Autowired ExecutionJournal journal;
    @Autowired TransactionTemplate transactions;
    // Fixture thẻ từ / POS V6 và người dùng tester; không lấy kết quả builder làm expected.
    final UUID actor=UUID.fromString("10000000-0000-0000-0000-000000000002");
    final UUID source=UUID.fromString("20000000-0000-0000-0000-000000000101");
    final UUID pos=UUID.fromString("40000000-0000-0000-0000-000000000101");

    ExecutionService.Create request(String type){
        UUID input=(UUID)cards.prepare(actor,new vn.acq.simulator.cardinput.CardInputService.Input("MOCK",type,pos,"MAGSTRIPE_FIXTURE",source,null,null,"NO_PIN")).get("cardInputId");
        return new ExecutionService.Create("MOCK",type,null,pos,"RETAIL".equals(type)?"12345":null,"VND",null,null,input);
    }
    UUID create(String type){return service.create(actor,UUID.randomUUID().toString(),request(type)).id();}

    @Test void acceptedSnapshotEventAndDiscoverableIntentAreAtomic(){
        String key=UUID.randomUUID().toString();
        var request=request("RETAIL");
        UUID id=service.create(actor,key,request).id();
        assertThat(service.create(actor,key,request)).isEqualTo(new ExecutionService.Submission(false,id));
        var persisted=repository.owned(id,actor,false).getFirst();
        assertThat(persisted).containsEntry("delivery_status","ACCEPTED").containsEntry("amount_minor",12345L)
            .containsEntry("version",0L);
        assertThat(persisted.get("request_snapshot").toString()).contains("12345","VND");
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_events WHERE execution_id=? AND event_type='ACCEPTED'",Integer.class,id)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isZero();
        transactions.executeWithoutResult(status->{
            assertThat(repository.nextRetail().getFirst()).containsEntry("id",id);
            repository.start(id,3000,false);
            assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isEqualTo(1);
            assertThat(repository.owned(id,actor,false).getFirst()).containsEntry("delivery_status","SENDING").containsEntry("version",1L);
        });
    }

    @Test void rollbackLeavesNoIntent(){
        String key=UUID.randomUUID().toString();
        var before=db.queryForMap("SELECT (SELECT count(*) FROM transaction_executions) AS executions, (SELECT count(*) FROM send_attempts) AS attempts, (SELECT count(*) FROM transaction_events) AS events");
        // Gây lỗi sau INSERT execution ngay tại event ACCEPTED, trước khi worker có quyền gửi.
        db.execute("CREATE FUNCTION schema_test_reject_acceptance() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'schema-test-acceptance-failure'; END; $$");
        db.execute("CREATE TRIGGER schema_test_reject_acceptance BEFORE INSERT ON transaction_events FOR EACH ROW WHEN (NEW.event_type='ACCEPTED') EXECUTE FUNCTION schema_test_reject_acceptance()");
        try{
            assertThatThrownBy(()->service.create(actor,key,request("RETAIL"))).hasStackTraceContaining("schema-test-acceptance-failure");
        }finally{
            db.execute("DROP TRIGGER schema_test_reject_acceptance ON transaction_events");
            db.execute("DROP FUNCTION schema_test_reject_acceptance()");
        }
        assertThat(repository.submission(actor,key)).isEmpty();
        assertThat(db.queryForMap("SELECT (SELECT count(*) FROM transaction_executions) AS executions, (SELECT count(*) FROM send_attempts) AS attempts, (SELECT count(*) FROM transaction_events) AS events")).isEqualTo(before);
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions WHERE requested_by=? AND idempotency_key=?",Integer.class,actor,key)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts a LEFT JOIN transaction_executions e ON e.id=a.execution_id WHERE e.id IS NULL",Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_events e LEFT JOIN transaction_executions x ON x.id=e.execution_id WHERE x.id IS NULL",Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM messages WHERE direction='OUTBOUND'",Integer.class)).isZero();
    }

    @Test void snapshotAndHistoryCannotBeChanged(){
        transactions.executeWithoutResult(status->{
            UUID id=create("RETAIL");
            assertThatThrownBy(()->db.update("UPDATE transaction_executions SET request_snapshot='{}' WHERE id=?",id))
                .hasStackTraceContaining("Không sửa dữ liệu yêu cầu hoặc snapshot đã lưu");
            status.setRollbackOnly();
        });
        transactions.executeWithoutResult(status->{
            UUID id=create("RETAIL");
            assertThatThrownBy(()->db.update("DELETE FROM transaction_executions WHERE id=?",id)).hasStackTraceContaining("chỉ cho phép thêm bản ghi");
            status.setRollbackOnly();
        });
    }

    @Test void balanceCannotReferenceAnotherExecutionsResponse(){
        var before=rowCounts();
        assertThatThrownBy(()->transactions.executeWithoutResult(status->{
            UUID first=create("BALANCE_INQUIRY"),second=create("BALANCE_INQUIRY");
            approve(first);approve(second);
            UUID message=response(first);
            journal.processed(message,first,"APPLIED");
            repository.balance(second,message,"AVAILABLE","VND",100L,Instant.now());
            db.execute("SET CONSTRAINTS ALL IMMEDIATE");
            status.setRollbackOnly();
        })).hasStackTraceContaining("balance_observation_source");
        assertThat(rowCounts()).isEqualTo(before);
    }

    @Test void balanceNeedsAppliedApprovedInboundResponse(){
        assertThatThrownBy(()->transactions.executeWithoutResult(status->{
            UUID id=create("BALANCE_INQUIRY");
            approve(id);
            UUID message=response(id);
            repository.balance(id,message,"AVAILABLE","VND",100L,Instant.now());
            db.execute("SET CONSTRAINTS ALL IMMEDIATE");
            status.setRollbackOnly();
        })).hasStackTraceContaining("balance_observation_source");
    }

    @Test void declinedResponseCannotSupplyBalance(){
        assertThatThrownBy(()->transactions.executeWithoutResult(status->{
            UUID id=create("BALANCE_INQUIRY");
            repository.start(id,3000,false);
            repository.applyResponse(id,Map.of("businessOutcome","DECLINED","responseCode","MOCK_DECLINED"),Instant.now(),false);
            UUID message=response(id);
            journal.processed(message,id,"APPLIED");
            repository.balance(id,message,"AVAILABLE","VND",100L,Instant.now());
            db.execute("SET CONSTRAINTS ALL IMMEDIATE");
            status.setRollbackOnly();
        })).hasStackTraceContaining("balance_observation_source");
    }

    @Test void outboundMessageCannotSupplyBalance(){
        assertThatThrownBy(()->transactions.executeWithoutResult(status->{
            UUID id=create("BALANCE_INQUIRY");approve(id);
            UUID version=(UUID)repository.owned(id,actor,false).getFirst().get("connection_version_id");
            UUID message=journal.outbound(version,id,Map.of("mti","0200"));
            journal.processed(message,id,"APPLIED");
            repository.balance(id,message,"AVAILABLE","VND",100L,Instant.now());
            db.execute("SET CONSTRAINTS ALL IMMEDIATE");
            status.setRollbackOnly();
        })).hasStackTraceContaining("balance_observation_source");
    }

    @Test void anotherConnectionCannotSupplyBalance(){
        assertThatThrownBy(()->transactions.executeWithoutResult(status->{
            UUID id=create("BALANCE_INQUIRY");approve(id);
            UUID message=journal.inbound(UUID.fromString("60000000-0000-0000-0000-000000000001"),id,Instant.now(),Map.of(),"VALID");
            journal.processed(message,id,"APPLIED");
            repository.balance(id,message,"AVAILABLE","VND",100L,Instant.now());
            db.execute("SET CONSTRAINTS ALL IMMEDIATE");
            status.setRollbackOnly();
        })).hasStackTraceContaining("balance_observation_source");
    }

    @Test void matchedUnassignedResponseCanSupplyBalanceAfterAppliedEvent(){
        transactions.executeWithoutResult(status->{
            UUID id=create("BALANCE_INQUIRY");
            UUID version=(UUID)repository.owned(id,actor,false).getFirst().get("connection_version_id");
            UUID message=journal.inbound(version,null,Instant.now(),Map.of("responseCode","MOCK_APPROVED"),"VALID");
            approve(id);
            repository.balance(id,message,"AVAILABLE","VND",0L,Instant.now());
            journal.processed(message,id,"APPLIED");
            db.execute("SET CONSTRAINTS ALL IMMEDIATE");
            assertThat(repository.balances(id)).singleElement().satisfies(row->assertThat(row).containsEntry("amountMinor","0"));
            status.setRollbackOnly();
        });
    }

    @Test void upgradeFromV12PreservesSnapshotAndValidObservation(){
        var fixture=migrationFixture(false);
        String snapshot=fixture.db().queryForObject("SELECT request_snapshot::text FROM transaction_executions WHERE id=?",String.class,fixture.execution());
        assertThat(fixture.latest().migrate().migrationsExecuted).isEqualTo(4);
        assertThat(fixture.db().queryForObject("SELECT count(*) FROM execution_dispatch_claims",Integer.class)).isZero();
        assertThat(fixture.db().queryForObject("SELECT request_snapshot::text FROM transaction_executions WHERE id=?",String.class,fixture.execution())).isEqualTo(snapshot);
        assertThat(fixture.db().queryForObject("SELECT amount_minor FROM balance_observations WHERE execution_id=?",Long.class,fixture.execution())).isZero();
        assertThat(fixture.db().queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=? AND result='APPLIED'",Integer.class,fixture.execution())).isEqualTo(1);
    }

    @Test void upgradeRefusesInconsistentHistoryWithoutDeletingIt(){
        var fixture=migrationFixture(true);
        assertThatThrownBy(()->fixture.latest().migrate()).hasStackTraceContaining("balance_observation_source");
        assertThat(fixture.db().queryForObject("SELECT count(*) FROM balance_observations WHERE execution_id=?",Integer.class,fixture.execution())).isEqualTo(1);
        assertThat(fixture.db().queryForObject("SELECT max(version::int) FROM flyway_schema_history WHERE success",Integer.class)).isEqualTo(12);
    }

    record MigrationFixture(JdbcTemplate db,Flyway latest,UUID execution){}
    MigrationFixture migrationFixture(boolean inconsistent){
        // Schema riêng trên PostgreSQL thật; container tự hủy toàn bộ dữ liệu thử khi kết thúc lớp.
        String schema="upgrade_"+UUID.randomUUID().toString().replace("-","");
        String url=postgres.getJdbcUrl()+"&currentSchema="+schema;
        var source=new DriverManagerDataSource(url,postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(source).schemas(schema).target("12").load().migrate();
        var fixtureDb=new JdbcTemplate(source);
        UUID execution=UUID.randomUUID(),other=UUID.randomUUID(),message=UUID.randomUUID();
        for(UUID id:new UUID[]{execution,other}){
            fixtureDb.update("""
                INSERT INTO transaction_executions(id,environment,transaction_type,requested_by,idempotency_key,request_hash,
                    source_profile_id,terminal_id,terminal_type,connection_version_id,message_template_version_id,
                    currency,request_snapshot,business_outcome)
                VALUES (?,'MOCK','BALANCE_INQUIRY','10000000-0000-0000-0000-000000000002',?,repeat('a',64),
                    '20000000-0000-0000-0000-000000000001','40000000-0000-0000-0000-000000000001','POS',
                    '60000000-0000-0000-0000-000000000009','70000000-0000-0000-0000-000000000010',
                    'VND','{"fixture":"DB-01-V12","sourceRef":"mock-fixture:v1"}','NOT_EVALUATED')
                """,id,id.toString());
            fixtureDb.update("""
                UPDATE transaction_executions SET delivery_status='RESPONSE_RECEIVED',business_outcome='APPROVED',
                    send_started_at=now(),response_deadline_at=now()+interval '3 seconds',response_received_at=now(),response_processed_at=now()
                WHERE id=?
                """,id);
        }
        fixtureDb.update("""
            INSERT INTO messages(id,environment,connection_version_id,execution_id,direction,received_at,redacted_fields,redaction_version,parse_status)
            VALUES (?,'MOCK','60000000-0000-0000-0000-000000000009',?,'INBOUND',now(),'{}','v1','VALID')
            """,message,inconsistent?other:execution);
        fixtureDb.update("INSERT INTO message_processing_events(message_id,environment,execution_id,result) VALUES (?,'MOCK',?,'APPLIED')",message,execution);
        fixtureDb.update("""
            INSERT INTO balance_observations(execution_id,message_id,environment,balance_type,currency,amount_minor,observed_at)
            VALUES (?,?,'MOCK','AVAILABLE','VND',0,now())
            """,execution,message);
        return new MigrationFixture(fixtureDb,Flyway.configure().dataSource(source).schemas(schema).load(),execution);
    }

    UUID response(UUID execution){
        UUID version=(UUID)repository.owned(execution,actor,false).getFirst().get("connection_version_id");
        return journal.inbound(version,execution,Instant.now(),Map.of("responseCode","MOCK_APPROVED"),"VALID");
    }

    void approve(UUID id){
        repository.start(id,3000,false);
        repository.applyResponse(id,Map.of("businessOutcome","APPROVED","responseCode","MOCK_APPROVED"),Instant.now(),false);
    }

    Map<String,Object> rowCounts(){
        return db.queryForMap("""
            SELECT (SELECT count(*) FROM transaction_executions) AS executions,
                (SELECT count(*) FROM transaction_events) AS events,(SELECT count(*) FROM send_attempts) AS attempts,
                (SELECT count(*) FROM messages) AS messages,(SELECT count(*) FROM message_processing_events) AS processing,
                (SELECT count(*) FROM balance_observations) AS balances
            """);
    }
}
