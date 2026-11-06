package vn.acq.simulator.transaction;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import vn.acq.simulator.transaction.port.ExecutionTransport;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties="acq.worker-enabled=false")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class RecoveryTest {
    @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);
        r.add("spring.datasource.password",postgres::getPassword);
        r.add("acq.jwt-secret",()->"task10-stable-secret-at-least32-characters");
        r.add("acq.bootstrap-password",()->"Task10Only123!");
    }
    @Autowired JdbcTemplate db;@Autowired ExecutionService service;@Autowired ExecutionWorker worker;
    @Autowired ExecutionRepository repository;@Autowired ExecutionJournal journal;@Autowired TransactionTemplate tx;
    @Autowired RecoveryWorker recovery;@Autowired DeadlineService deadlines;@Autowired TransactionLifecycle lifecycle;@Autowired RetailHandler retail;
    @Autowired ExecutionTransport transport;@Autowired vn.acq.simulator.cardinput.CardInputService cards;@Autowired com.fasterxml.jackson.databind.ObjectMapper json;
    @BeforeEach void isolate(){
        db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE delivery_status='ACCEPTED'");
        // Bản sao cấu hình MOCK chỉ dùng để dừng ở ranh giới claim, không mở socket.
        UUID version=UUID.randomUUID();
        db.update("""
            INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
            SELECT ?,profile_id,environment,1000+(SELECT count(*) FROM connection_versions),
                settings||'{"persistent":true,"host":"127.0.0.1","port":9,"connectTimeoutMs":100}'::jsonb,created_by
            FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000012'
            """,version);
        db.update("UPDATE active_configuration_bindings SET connection_version_id=? WHERE transaction_type='RETAIL' AND environment='MOCK'",version);
    }
    UUID accepted(){
        UUID user=UUID.fromString("10000000-0000-0000-0000-000000000002"),pos=UUID.fromString("40000000-0000-0000-0000-000000000101");
        UUID card=(UUID)cards.prepare(user,new vn.acq.simulator.cardinput.CardInputService.Input("MOCK","RETAIL",pos,"MAGSTRIPE_FIXTURE",UUID.fromString("20000000-0000-0000-0000-000000000101"),null,null,"NO_PIN")).get("cardInputId");
        return service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK","RETAIL",null,pos,"100","VND",null,null,card)).id();
    }
    Map<String,Object> row(UUID id){return db.queryForMap("SELECT * FROM transaction_executions WHERE id=?",id);}
    void started(UUID id,int timeout){tx.executeWithoutResult(s->repository.start(id,timeout,true));}
    @Test void onePersistentIntentCannotBeClaimedTwice(){
        UUID id=accepted();assertThat(worker.claim()).isEqualTo(id);
        var prepared=row(id).get("correlation_data").toString();
        assertThat(worker.claim()).as("committed preparation reserves the first send").isNull();
        assertThat(row(id).get("correlation_data").toString()).isEqualTo(prepared);
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isZero();
    }
    @Test void restartAfterUncertainWriteDoesNotReplay(){
        UUID id=accepted();started(id,30000);worker.recover();worker.recover();
        assertThat(row(id).get("delivery_status")).isEqualTo("SENT_UNKNOWN");
        assertThat(worker.claim()).isNull();
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isOne();
        assertThat(db.queryForObject("SELECT result FROM send_attempts WHERE execution_id=?",String.class,id)).isEqualTo("SENT_UNKNOWN");
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_events WHERE execution_id=? AND event_type='RECOVERY_SENT_UNKNOWN'",Integer.class,id)).isOne();
    }
    @Test void recoveryExpiresInterruptedDeadlineWithoutSending()throws Exception{
        UUID id=accepted();started(id,1);var deadline=row(id).get("response_deadline_at");Thread.sleep(10);
        worker.recover();
        assertThat(row(id).get("delivery_status")).isEqualTo("TIMED_OUT");
        assertThat(row(id).get("timed_out_at")).isEqualTo(deadline);
        assertThat(worker.claim()).isNull();
    }
    @Test void lateApprovalKeepsTimedOutAt(){
        UUID id=accepted();started(id,30000);Instant deadline=((Timestamp)row(id).get("response_deadline_at")).toInstant();
        tx.executeWithoutResult(s->repository.timedOut(id));
        worker.complete(id,Map.of("responseCode","D0","businessOutcome","APPROVED"));
        assertThat(row(id).get("timed_out_at")).isEqualTo(Timestamp.from(deadline));
        assertThat(row(id).get("delivery_status")).isEqualTo("RESPONSE_RECEIVED");
    }
    ExecutionWorker worker(ExecutionTransport port){return new ExecutionWorker(repository,tx,journal,port,false,lifecycle,retail,recovery,deadlines);}
    @Test void staleDispatchFailureCannotOverwriteRecoveredFirstSend()throws Exception{
        UUID id=accepted();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        var sends=new java.util.concurrent.atomic.AtomicInteger();
        ExecutionTransport port=new ExecutionTransport(){
            public Map<String,Object> prepare(Map<String,Object> settings,long amount,String currency,long reference){return Map.of("amount",amount,"currency",currency);}
            public Map<String,Object> exchange(Map<String,Object> settings,Map<String,Object> prepared,Runnable written){throw new AssertionError("persistent only");}
            public void send(UUID version,Map<String,Object> settings,Map<String,Object> prepared,Runnable starting,Runnable written)throws Failure{
                if(sends.incrementAndGet()==1){entered.countDown();try{if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("release");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}throw new Failure(true,"OLD_CONNECT_FAILED",null);}
                starting.run();written.run();
            }
        };
        var old=worker(port);var next=worker(port);
        try(var pool=Executors.newSingleThreadExecutor()){
            var task=pool.submit(old::processNext);
            try{
                assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
                assertThat(recovery.recoverPending(Instant.now()).releasedPreparations()).isOne();
                next.processNext();assertThat(row(id).get("delivery_status")).isEqualTo("WAITING_RESPONSE");
            }finally{release.countDown();}
            task.get(5,TimeUnit.SECONDS);
        }
        assertThat(row(id).get("delivery_status")).isEqualTo("WAITING_RESPONSE");
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isOne();
    }
    @Test void deadlineBoundaryIsIdempotentAndLateApprovalKeepsHistory(){
        UUID id=accepted();started(id,30000);Instant deadline=((Timestamp)row(id).get("response_deadline_at")).toInstant();
        assertThat(deadlines.expire(id,deadline.minusNanos(1)).get("deliveryStatus")).isEqualTo("SENDING");
        assertThat(deadlines.expire(id,deadline).get("deliveryStatus")).isEqualTo("TIMED_OUT");
        long version=((Number)row(id).get("version")).longValue();deadlines.expire(id,deadline.plusSeconds(1));
        assertThat(row(id).get("version")).isEqualTo(version);
        lifecycle.complete(id,Map.of("responseCode","D0","businessOutcome","APPROVED"),deadline.plusMillis(1));
        assertThat(row(id).get("timed_out_at")).isEqualTo(Timestamp.from(deadline));
        assertThat(row(id).get("late_response_received_at")).isEqualTo(Timestamp.from(deadline.plusMillis(1)));
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_events WHERE execution_id=? AND event_type='TIMED_OUT'",Integer.class,id)).isOne();
    }
    @Test void completedWriteRemainsCompletedAcrossRepeatedRecovery(){
        UUID id=accepted();started(id,30000);tx.executeWithoutResult(s->{repository.writeCompleted(id);repository.waiting(id);});
        recovery.recoverPending(Instant.now());recovery.recoverPending(Instant.now());
        assertThat(db.queryForObject("SELECT result FROM send_attempts WHERE execution_id=?",String.class,id)).isEqualTo("WRITE_COMPLETED");
        assertThat(row(id).get("delivery_status")).isEqualTo("SENT_UNKNOWN");assertThat(worker.claim()).isNull();
    }
    @Test void peerTimeoutCodeDoesNotInventLocalDeadlineExpiration(){
        UUID id=accepted();started(id,30000);lifecycle.complete(id,Map.of("responseCode","Z9","businessOutcome","UNKNOWN"),Instant.now());
        deadlines.expire(id,Instant.now().plusSeconds(60));
        assertThat(row(id).get("response_code")).isEqualTo("Z9");assertThat(row(id).get("timed_out_at")).isNull();
        assertThat(row(id).get("delivery_status")).isEqualTo("RESPONSE_RECEIVED");
    }
    @Test void concurrentClaimsReserveOnlyOneFirstSend()throws Exception{
        UUID id=accepted();var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{gate.await();return worker.claim();});var b=pool.submit(()->{gate.await();return worker.claim();});gate.countDown();
            assertThat(Arrays.asList(a.get(5,TimeUnit.SECONDS),b.get(5,TimeUnit.SECONDS))).containsExactlyInAnyOrder(id,null);
        }
        assertThat(db.queryForObject("SELECT count(*) FROM execution_dispatch_claims WHERE execution_id=?",Integer.class,id)).isOne();
    }
    @Test void recoveredPreparationAdvancesRevisionAndAllowsOnlyFirstAttempt(){
        UUID id=accepted();assertThat(worker.claim()).isEqualTo(id);long version=((Number)row(id).get("version")).longValue();
        assertThat(recovery.recoverPending(Instant.now()).releasedPreparations()).isOne();
        assertThat(((Number)row(id).get("version")).longValue()).isGreaterThan(version);
        assertThat(recovery.recoverPending(Instant.now()).releasedPreparations()).isZero();
        assertThat(worker.claim()).isEqualTo(id);assertThat(worker.claim()).isNull();
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isZero();
    }
    @Test void responseAndDeadlineRaceKeepOneTimeoutAndOneAppliedOutcome()throws Exception{
        UUID id=accepted();started(id,30000);Instant deadline=((Timestamp)row(id).get("response_deadline_at")).toInstant();
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var expiry=pool.submit(()->{gate.await();return deadlines.expire(id,deadline.plusMillis(1));});
            var response=pool.submit(()->{gate.await();lifecycle.complete(id,Map.of("responseCode","D0","businessOutcome","APPROVED"),deadline.plusMillis(1));return null;});
            gate.countDown();expiry.get(5,TimeUnit.SECONDS);response.get(5,TimeUnit.SECONDS);
        }
        assertThat(row(id).get("business_outcome")).isEqualTo("APPROVED");assertThat(row(id).get("timed_out_at")).isEqualTo(Timestamp.from(deadline));
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_events WHERE execution_id=? AND event_type='TIMED_OUT'",Integer.class,id)).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM message_processing_events WHERE execution_id=? AND result='APPLIED'",Integer.class,id)).isOne();
    }
    @Test void databaseFailureAfterPossibleWriteStaysUncertainAndNeverReplays(){
        UUID id=accepted();var writes=new java.util.concurrent.atomic.AtomicInteger();
        db.execute("""
            CREATE FUNCTION reject_write_evidence() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN IF NEW.result='WRITE_COMPLETED' THEN RAISE EXCEPTION 'synthetic write evidence failure'; END IF; RETURN NEW; END; $$;
            CREATE TRIGGER reject_write_evidence BEFORE UPDATE ON send_attempts FOR EACH ROW EXECUTE FUNCTION reject_write_evidence()
            """);
        try{
            ExecutionTransport port=new ExecutionTransport(){
                public Map<String,Object> prepare(Map<String,Object> settings,long amount,String currency,long reference){return Map.of("amount",amount);}
                public Map<String,Object> exchange(Map<String,Object> settings,Map<String,Object> prepared,Runnable written){throw new AssertionError("persistent only");}
                public void send(UUID version,Map<String,Object> settings,Map<String,Object> prepared,Runnable starting,Runnable written){starting.run();writes.incrementAndGet();written.run();}
            };
            var instance=worker(port);instance.processNext();
            assertThat(row(id).get("delivery_status")).isEqualTo("SENT_UNKNOWN");
            assertThat(db.queryForObject("SELECT result FROM send_attempts WHERE execution_id=?",String.class,id)).isEqualTo("SENT_UNKNOWN");
            recovery.recoverPending(Instant.now());instance.processNext();assertThat(writes).hasValue(1);
            assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isOne();
        }finally{db.execute("DROP TRIGGER reject_write_evidence ON send_attempts; DROP FUNCTION reject_write_evidence()");}
    }
    @Test void tcpRestartAndLateApprovalNeverReplayOriginal()throws Exception{
        try(var server=new java.net.ServerSocket(0)){
            server.setSoTimeout(3000);Map<String,Object> settings;
            try(var in=getClass().getResourceAsStream("/integration/fixtures/retail/source-demo.json")){settings=json.readValue(in,new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){});}
            settings.put("port",server.getLocalPort());settings.put("responseTimeoutMs",100);
            UUID version=UUID.randomUUID(),user=UUID.fromString("10000000-0000-0000-0000-000000000002"),pos=UUID.fromString("40000000-0000-0000-0000-000000000101");
            db.update("INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES (?,'50000000-0000-0000-0000-000000000004','MOCK',10000,?::jsonb,'10000000-0000-0000-0000-000000000001')",version,json.writeValueAsString(settings));
            db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id='70000000-0000-0000-0000-000000000005' WHERE transaction_type='RETAIL' AND environment='MOCK'",version);
            UUID card=(UUID)cards.prepare(user,new vn.acq.simulator.cardinput.CardInputService.Input("MOCK","RETAIL",pos,"MAGSTRIPE_FIXTURE",UUID.fromString("20000000-0000-0000-0000-000000000101"),null,null,"NO_PIN")).get("cardInputId");
            UUID id=service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK","RETAIL",null,pos,"100","VND",null,null,card)).id();worker.processNext();
            try(var socket=server.accept()){
                socket.setSoTimeout(3000);var fields=RetailFlowTest.assertRequest(RetailFlowTest.readFrame(socket));
                String snapshot=row(id).get("request_snapshot").toString(),context=row(id).get("correlation_data").toString();
                Instant deadline=((Timestamp)row(id).get("response_deadline_at")).toInstant();
                Thread.sleep(Math.max(0,java.time.Duration.between(Instant.now(),deadline.plusMillis(20)).toMillis()));
                var restarted=worker(transport);restarted.recover();restarted.processNext();
                assertThat(row(id).get("timed_out_at")).isEqualTo(Timestamp.from(deadline));
                socket.setSoTimeout(100);assertThatThrownBy(()->socket.getInputStream().read()).isInstanceOf(java.net.SocketTimeoutException.class);
                RetailFlowTest.writeFrame(socket,RetailFlowTest.response(fields,"D0"));
                RetailFlowTest.await(()->"RESPONSE_RECEIVED".equals(row(id).get("delivery_status")));
                assertThat(row(id).get("business_outcome")).isEqualTo("APPROVED");assertThat(row(id).get("timed_out_at")).isEqualTo(Timestamp.from(deadline));
                assertThat(row(id).get("request_snapshot").toString()).isEqualTo(snapshot);assertThat(row(id).get("correlation_data").toString()).isEqualTo(context);
                assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isOne();
                assertThat(db.queryForObject("SELECT count(*) FROM messages WHERE execution_id=? AND direction='OUTBOUND'",Integer.class,id)).isOne();
            }
        }
    }
}
