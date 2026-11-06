package vn.acq.simulator.transaction;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import vn.acq.simulator.transaction.port.ExecutionTransport;
import vn.acq.simulator.napas.NapasCorrelation;
import vn.acq.simulator.iso8583.IsoMessage;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties="acq.worker-enabled=false")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class ResponseMatcherTest {
    @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);
        r.add("spring.datasource.password",postgres::getPassword);
        r.add("acq.jwt-secret",()->"integration-only-secret-at-least-32-bytes-long");
        r.add("acq.bootstrap-password",()->"IntegrationOnly123!");
    }
    @Autowired JdbcTemplate db;
    @Autowired ExecutionService service;
    @Autowired vn.acq.simulator.cardinput.CardInputService cards;
    ExecutionService.Create request(){
        UUID owner=db.queryForObject("SELECT id FROM app_users WHERE username='tester'",UUID.class);
        UUID terminal=UUID.fromString("40000000-0000-0000-0000-000000000101");
        UUID card=(UUID)cards.prepare(owner,new vn.acq.simulator.cardinput.CardInputService.Input("MOCK","RETAIL",terminal,"MAGSTRIPE_FIXTURE",UUID.fromString("20000000-0000-0000-0000-000000000101"),null,null,"NO_PIN")).get("cardInputId");
        return new ExecutionService.Create("MOCK","RETAIL",null,terminal,"150000","VND",null,null,card);
    }
    @Autowired ExecutionWorker worker;
    @Autowired ExecutionRepository repository;
    @Autowired ExecutionJournal journal;
    @Autowired TransactionTemplate tx;
    @Autowired NapasCorrelation correlation;
    @Autowired vn.acq.simulator.transaction.port.BalanceResponseReader balances;
    UUID execution(String key){
        UUID id=service.create(db.queryForObject("SELECT id FROM app_users WHERE username='tester'",UUID.class),UUID.randomUUID().toString(),request()).id();
        tx.executeWithoutResult(s->{repository.saveCorrelation(id,journal.encode(Map.of("verification",Map.of("key",key,"echo","original"))));repository.start(id,30000,true);});
        return id;
    }
    UUID version(UUID id){return (UUID)db.queryForMap("SELECT connection_version_id FROM transaction_executions WHERE id=?",id).get("connection_version_id");}
    ExecutionTransport.Incoming incoming(String key,String echo,String rc){return new ExecutionTransport.Incoming(){
        public String correlationKey(){return key;}public Instant receivedAt(){return Instant.now();}
        public Map<String,Object> trace(){return Map.of("responseCode",rc);}
        public Map<String,Object> validate(Map<String,Object> prepared){
            if(!Objects.equals(((Map<?,?>)prepared.get("verification")).get("echo"),echo))throw new IllegalArgumentException("ECHO");
            return Map.of("responseCode",rc,"businessOutcome","UNKNOWN","responseDigest",rc);
        }
    };}
    long events(UUID id,String result){return db.queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=? AND result=?",Long.class,id,result);}
    @Test void reorderedResponsesMatchOriginalAndChangedEchoIsRejected(){
        String a=UUID.randomUUID().toString(),b=UUID.randomUUID().toString();UUID first=execution(a),second=execution(b);
        String c=UUID.randomUUID().toString(),d=UUID.randomUUID().toString(),e=UUID.randomUUID().toString();
        UUID third=execution(c),fourth=execution(d),fifth=execution(e);
        worker.receive(version(second),incoming(b,"original","B1"));worker.receive(version(first),incoming(a,"changed","A1"));
        worker.receive(version(fifth),incoming(e,"original","E1"));worker.receive(version(third),incoming(c,"original","C1"));
        assertThat(db.queryForObject("SELECT response_code FROM transaction_executions WHERE id=?",String.class,second)).isEqualTo("B1");
        assertThat(events(first,"INVALID")).isEqualTo(1);assertThat(events(first,"APPLIED")).isZero();
        worker.receive(version(first),incoming(a,"original","A1"));assertThat(events(first,"APPLIED")).isEqualTo(1);
        worker.receive(version(fourth),incoming(d,"original","D1"));
        for(var pair:Map.of(first,"A1",second,"B1",third,"C1",fourth,"D1",fifth,"E1").entrySet()){
            assertThat(db.queryForObject("SELECT response_code FROM transaction_executions WHERE id=?",String.class,pair.getKey())).isEqualTo(pair.getValue());
            assertThat(events(pair.getKey(),"APPLIED")).isEqualTo(1);
        }
    }
    @Test void appliedOutcomeCannotBeChangedUnderExistingObservationSourceGuard(){
        String key=UUID.randomUUID().toString();UUID id=execution(key);worker.receive(version(id),incoming(key,"original","Z9"));
        assertThatThrownBy(()->db.update("UPDATE transaction_executions SET response_code='00',business_outcome='APPROVED' WHERE id=?",id))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(db.queryForObject("SELECT response_code FROM transaction_executions WHERE id=?",String.class,id)).isEqualTo("Z9");
    }
    @Test void unexpectedMtiCannotCollideWithExpectedResponse(){
        var fields=Map.of(7,"1104010203",11,"123456",32,"123456",37,"123456789012",41,"TERM0001");
        assertThat(correlation.key(IsoMessage.text("0810",fields,true))).isNotEqualTo(correlation.key(IsoMessage.text("0210",fields,true)));
    }
    @Test void concurrentDuplicatesAndConflictRetainOriginalCodeAndAppendEvidence()throws Exception{
        String key=UUID.randomUUID().toString();UUID id=execution(key);UUID version=version(id);
        long revision=db.queryForObject("SELECT version FROM transaction_executions WHERE id=?",Long.class,id);
        try(var pool=Executors.newFixedThreadPool(4)){
            var gate=new CountDownLatch(1);var futures=new ArrayList<Future<?>>();
            for(int i=0;i<4;i++)futures.add(pool.submit(()->{gate.await();worker.receive(version,incoming(key,"original","Q1"));return null;}));
            gate.countDown();for(var future:futures)future.get(10,TimeUnit.SECONDS);
        }
        assertThat(events(id,"APPLIED")).isEqualTo(1);assertThat(events(id,"DUPLICATE")).isEqualTo(3);
        worker.receive(version,incoming(key,"original","Q2"));assertThat(events(id,"CONFLICT")).isEqualTo(1);
        assertThat(db.queryForObject("SELECT response_code FROM transaction_executions WHERE id=?",String.class,id)).isEqualTo("Q1");
        assertThat(db.queryForObject("SELECT version FROM transaction_executions WHERE id=?",Long.class,id)).isGreaterThan(revision);
        assertThat(db.queryForObject("SELECT review_status FROM transaction_executions WHERE id=?",String.class,id)).isEqualTo("REQUIRED");
    }
    @Test void duplicateEvidenceAdvancesRevisionWithoutApplyingBusinessAgain(){
        String key=UUID.randomUUID().toString();UUID id=execution(key);
        worker.receive(version(id),incoming(key,"original","Z9"));
        long previous=db.queryForObject("SELECT version FROM transaction_executions WHERE id=?",Long.class,id);
        worker.receive(version(id),incoming(key,"original","Z9"));
        assertThat(db.queryForObject("SELECT version FROM transaction_executions WHERE id=?",Long.class,id)).isGreaterThan(previous);
        assertThat(events(id,"APPLIED")).isEqualTo(1);assertThat(events(id,"DUPLICATE")).isEqualTo(1);
    }
    @Test void contextCannotBeReplacedAfterStartingIo(){
        UUID id=execution(UUID.randomUUID().toString());
        assertThatThrownBy(()->db.update("UPDATE transaction_executions SET correlation_data='{}' WHERE id=?",id))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void sourceContextSurvivesNewMatcherAndSecretInstanceAfterTimeoutWithoutReplay(){
        var context=correlation.prepareSource("peer-a","retail-pos",SourceResponseMatchingTest.request(),SourceResponseMatchingTest.conditions(),Map.of());
        UUID user=db.queryForObject("SELECT id FROM app_users WHERE username='tester'",UUID.class);
        UUID id=service.create(user,UUID.randomUUID().toString(),request()).id();
        tx.executeWithoutResult(s->{repository.saveCorrelation(id,journal.encode(context.prepared()));repository.start(id,1,true);repository.timedOut(id);});
        var snapshot=db.queryForObject("SELECT request_snapshot::text FROM transaction_executions WHERE id=?",String.class,id);
        Instant deadline=db.queryForObject("SELECT response_deadline_at FROM transaction_executions WHERE id=?",java.sql.Timestamp.class,id).toInstant();
        // Dựng lại application objects: không có pending/cache nào được truyền cho matcher mới.
        var restarted=new TransactionLifecycle(repository,journal,tx,new ResponseMatcher(repository,journal),balances);
        var restartedCorrelation=new NapasCorrelation("integration-only-secret-at-least-32-bytes-long");
        restarted.receive(version(id),restartedCorrelation.incomingSource("peer-a","retail-pos",SourceResponseMatchingTest.response(),deadline.plusMillis(1)));
        assertThat(events(id,"APPLIED")).isEqualTo(1);
        var row=db.queryForMap("SELECT * FROM transaction_executions WHERE id=?",id);
        assertThat(row.get("response_code")).isEqualTo("Z9");assertThat(row.get("business_outcome")).isEqualTo("UNKNOWN");
        assertThat(row.get("timed_out_at")).isEqualTo(java.sql.Timestamp.from(deadline));
        assertThat(row.get("late_response_received_at")).isEqualTo(java.sql.Timestamp.from(deadline.plusMillis(1)));
        assertThat(db.queryForObject("SELECT request_snapshot::text FROM transaction_executions WHERE id=?",String.class,id)).isEqualTo(snapshot);
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Long.class,id)).isEqualTo(1);
        String persisted=db.queryForObject("SELECT correlation_data::text FROM transaction_executions WHERE id=?",String.class,id)
            +db.queryForObject("SELECT string_agg(redacted_fields::text,'') FROM messages WHERE execution_id=?",String.class,id)
            +db.queryForObject("SELECT string_agg(details::text,'') FROM transaction_events WHERE execution_id=?",String.class,id);
        assertThat(persisted).doesNotContain("9999990000000001");
    }
    @Test void wrongPeerLeavesUnmatchedAppendOnlyEvidenceWithoutChangingExecution(){
        String key=UUID.randomUUID().toString();UUID id=execution(key);
        long before=db.queryForObject("SELECT version FROM transaction_executions WHERE id=?",Long.class,id);
        UUID wrongVersion=UUID.fromString("60000000-0000-0000-0000-000000000004");
        worker.receive(wrongVersion,incoming(key,"original","X1"));
        assertThat(db.queryForObject("SELECT version FROM transaction_executions WHERE id=?",Long.class,id)).isEqualTo(before);
        assertThat(db.queryForObject("SELECT count(*) FROM message_processing_events p JOIN messages m ON m.id=p.message_id WHERE m.connection_version_id=? AND m.execution_id IS NULL AND p.result='UNMATCHED'",Long.class,wrongVersion)).isGreaterThan(0);
    }
}
