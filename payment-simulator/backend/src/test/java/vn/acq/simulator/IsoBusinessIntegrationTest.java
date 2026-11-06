package vn.acq.simulator;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import vn.acq.simulator.cardinput.CardInputService;
import vn.acq.simulator.common.exception.ApiException;
import vn.acq.simulator.transaction.*;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties="acq.worker-enabled=false")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class IsoBusinessIntegrationTest {
    @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);r.add("spring.datasource.password",postgres::getPassword);
        r.add("acq.jwt-secret",()->"iso-business-test-secret-with-at-least-32-bytes");r.add("acq.bootstrap-password",()->"BusinessOnly123!");
    }
    @Autowired ExecutionService service;@Autowired ExecutionWorker worker;@Autowired CardInputService cards;@Autowired JdbcTemplate db;
    @Autowired IdempotencyService keys;
    @Autowired ExecutionRepository repository;
    @Test void historicalScenarioFreeRequestsKeepTheirIdempotencyDigest(){
        for(String type:List.of("CASH","BALANCE_INQUIRY")){
            UUID terminal="CASH".equals(type)?atm:pos;
            var request=new ExecutionService.Create("MOCK",type,source,terminal,"CASH".equals(type)?"100000":null,"VND",null,null);
            var oldBody=new TreeMap<String,Object>();oldBody.put("environment","MOCK");oldBody.put("transactionType",type);
            oldBody.put("sourceProfileId",source.toString());oldBody.put("terminalId",terminal.toString());
            oldBody.put("amountMinor",request.amountMinor());oldBody.put("currency","VND");oldBody.put("sourceInputMethod","MANUAL");
            oldBody.put("note",null);oldBody.put("mockScenario","APPROVED");
            UUID id=UUID.randomUUID();String key=UUID.randomUUID().toString();
            repository.insertBusiness(id,user,key,keys.hash(oldBody),request,source,db.queryForMap("SELECT * FROM terminals WHERE id=?",terminal),
                db.queryForMap("SELECT * FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type=?",type),"{}",null);
            assertThat(service.create(user,key,request)).isEqualTo(new ExecutionService.Submission(false,id));
        }
    }
    @Test void historicalReversalRequestKeepsItsIdempotencyDigest(){
        UUID originalId=legacy("RESPONSE_RECEIVED"),id=UUID.randomUUID();String key=UUID.randomUUID().toString();
        var original=db.queryForMap("SELECT * FROM transaction_executions WHERE id=?",originalId);
        var binding=db.queryForMap("SELECT * FROM reversal_configuration_bindings WHERE original_connection_version_id=?",original.get("connection_version_id"));
        var body=new TreeMap<String,Object>();body.put("originalExecutionId",originalId.toString());body.put("reversalReason","USER_REQUEST");body.put("mockScenario","APPROVED");
        repository.insertReversal(id,user,key,keys.hash(body),original,"USER_REQUEST",binding,"{}");
        assertThat(service.reverse(user,key,originalId,new ExecutionService.Reversal("USER_REQUEST",null))).isEqualTo(new ExecutionService.Submission(false,id));
    }
    @Test void startupRejectsCustomTargets(){
        var tx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(db.getDataSource()));
        UUID custom;
        try(var peer=new LabTcpPeer()){custom=peer.bind(db);}
        assertThatThrownBy(()->new vn.acq.simulator.napas.LabTcpBindingInitializer(db,tx,custom.toString()).initialize())
            .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void malformedHistoricalConnectorsCannotStarveTheQueue(){
        for(String value:List.of("{}","{\"connector\":\"UNKNOWN\"}")){
            UUID version=UUID.randomUUID();
            db.update("INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES (?,'50000000-0000-0000-0000-000000000012','MOCK',100000+(SELECT count(*) FROM connection_versions),?::jsonb,?)",version,value,user);
            UUID old=UUID.randomUUID();
            db.update("INSERT INTO transaction_executions(id,environment,transaction_type,requested_by,idempotency_key,request_hash,source_profile_id,terminal_id,terminal_type,connection_version_id,message_template_version_id,amount_minor,currency,request_snapshot,business_outcome) VALUES (?,'MOCK','RETAIL',?,?,repeat('a',64),?,?,'POS',?,'70000000-0000-0000-0000-000000000012',150000,'VND','{}','NOT_EVALUATED')",old,user,UUID.randomUUID().toString(),source,pos,version);
            worker.processNext();
            assertThat(service.detail(old,user,false)).containsEntry("deliveryStatus","FAILED_NOT_SENT");
            assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,old)).isZero();
        }
    }
    final UUID user=UUID.fromString("10000000-0000-0000-0000-000000000002"),source=UUID.fromString("20000000-0000-0000-0000-000000000101"),pos=UUID.fromString("40000000-0000-0000-0000-000000000101"),atm=UUID.fromString("40000000-0000-0000-0000-000000000012");
    @BeforeEach void bindings(){db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000012',message_template_version_id=CASE transaction_type WHEN 'RETAIL' THEN '70000000-0000-0000-0000-000000000012'::uuid WHEN 'CASH' THEN '70000000-0000-0000-0000-000000000013'::uuid ELSE '70000000-0000-0000-0000-000000000014'::uuid END WHERE environment='MOCK'");}
    UUID card(String type,UUID terminal){return (UUID)cards.prepare(user,new CardInputService.Input("MOCK",type,terminal,"MAGSTRIPE_FIXTURE",source,null,null,"NO_PIN")).get("cardInputId");}
    ExecutionService.Create request(String type,UUID terminal,UUID card,String scenario){return new ExecutionService.Create("MOCK",type,null,terminal,"BALANCE_INQUIRY".equals(type)?null:"150000","VND",null,null,card,scenario);}
    void denied(Runnable fn,String code){assertThatThrownBy(fn::run).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo(code));}
    @AfterEach void finishAccepted(){db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE delivery_status='ACCEPTED'");}
    @Test void legacyJsonBindingCannotAdmitFinancialWork(){
        db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000001' WHERE environment='MOCK' AND transaction_type='RETAIL'");
        long before=db.queryForObject("SELECT count(*) FROM transaction_executions",Long.class);
        assertThatThrownBy(()->service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK","RETAIL",source,pos,"150000","VND",null,null))).isInstanceOfSatisfying(ApiException.class,e->{assertThat(e.code).isEqualTo("TCP_CONNECTOR_REQUIRED");assertThat(e.status).isEqualTo(422);});
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions",Long.class)).isEqualTo(before);
    }
    UUID legacy(String status){
        UUID id=UUID.randomUUID();
        db.update("""
            INSERT INTO transaction_executions(id,environment,transaction_type,requested_by,idempotency_key,request_hash,
                source_profile_id,terminal_id,terminal_type,connection_version_id,message_template_version_id,
                amount_minor,currency,request_snapshot,business_outcome,delivery_status,response_code,response_received_at,response_processed_at)
            VALUES (?,'MOCK','RETAIL',?, ?,repeat('a',64),?,?,'POS','60000000-0000-0000-0000-000000000001',
                '70000000-0000-0000-0000-000000000001',150000,'VND',
                '{"configuration":{"connector":"MOCK_JSON"},"source":{"displayName":"Legacy history"}}'::jsonb,
                'NOT_EVALUATED','ACCEPTED',NULL,NULL,NULL)
            """,id,user,UUID.randomUUID().toString(),source,pos);
        if("RESPONSE_RECEIVED".equals(status)){repository.start(id,3000,false);repository.applyResponse(id,Map.of("businessOutcome","APPROVED","responseCode","MOCK_APPROVED"),java.time.Instant.now(),false);}
        return id;
    }
    @Test void legacyJsonHistoryRemainsReadableAndAcceptedWorkIsNeverReplayed(){
        UUID completed=legacy("RESPONSE_RECEIVED"),accepted=legacy("ACCEPTED");
        String snapshot=db.queryForObject("SELECT request_snapshot::text FROM transaction_executions WHERE id=?",String.class,completed);
        worker.processNext();worker.processNext();
        assertThat(service.detail(completed,user,false)).containsEntry("businessOutcome","APPROVED").containsEntry("responseCode","MOCK_APPROVED");
        assertThat(service.detail(accepted,user,false)).containsEntry("deliveryStatus","FAILED_NOT_SENT");
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id IN (?,?)",Integer.class,completed,accepted)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT request_snapshot::text FROM transaction_executions WHERE id=?",String.class,completed)).isEqualTo(snapshot);
    }
    @Test void startupSelectionIsIdempotentAuditedAndPreservesCustomBinding(){
        var tx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(db.getDataSource()));
        var init=new vn.acq.simulator.napas.LabTcpBindingInitializer(db,tx,"60000000-0000-0000-0000-000000000013");
        init.initialize();int count=db.queryForObject("SELECT count(*) FROM admin_audit_events WHERE action='LAB_TCP_STARTUP_SELECTION'",Integer.class);
        init.initialize();assertThat(db.queryForObject("SELECT count(*) FROM admin_audit_events WHERE action='LAB_TCP_STARTUP_SELECTION'",Integer.class)).isEqualTo(count);
        assertThat(count).isEqualTo(3);
        db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000006' WHERE environment='MOCK' AND transaction_type='RETAIL'");
        init.initialize();assertThat(db.queryForObject("SELECT connection_version_id FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL'",UUID.class)).isEqualTo(UUID.fromString("60000000-0000-0000-0000-000000000006"));
    }
    @Test void missingConnectorIsRejectedAsConfigurationErrorByApi(){
        UUID prepared=card("RETAIL",pos),version=UUID.randomUUID();
        db.update("INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by) VALUES (?,'50000000-0000-0000-0000-000000000012','MOCK',200000+(SELECT count(*) FROM connection_versions),'{}'::jsonb,?)",version,user);
        db.update("UPDATE active_configuration_bindings SET connection_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",version);
        denied(()->cards.options("MOCK","RETAIL",pos),"TCP_CONNECTOR_REQUIRED");
        denied(()->service.create(user,UUID.randomUUID().toString(),request("RETAIL",pos,prepared,null)),"TCP_CONNECTOR_REQUIRED");
    }
    @Test void cardScopeIncludesBusinessTerminalAndOwner(){
        UUID id=card("BALANCE_INQUIRY",atm);
        denied(()->service.create(user,UUID.randomUUID().toString(),request("CASH",atm,id,null)),"CARD_INPUT_CONTEXT_MISMATCH");
        denied(()->service.create(user,UUID.randomUUID().toString(),request("BALANCE_INQUIRY",pos,id,null)),"CARD_INPUT_CONTEXT_MISMATCH");
        denied(()->service.create(UUID.fromString("10000000-0000-0000-0000-000000000001"),UUID.randomUUID().toString(),request("BALANCE_INQUIRY",atm,id,null)),"CARD_INPUT_NOT_FOUND");
        denied(()->card("CASH",pos),"MASTER_DATA_UNAVAILABLE");
    }
    @Test void tcpRejectsInternalScenariosAndRequiresFixture(){
        for(String type:List.of("RETAIL","CASH","BALANCE_INQUIRY")){
            UUID terminal="CASH".equals(type)?atm:pos;UUID id=card(type,terminal);
            assertThatThrownBy(()->service.create(user,UUID.randomUUID().toString(),request(type,terminal,id,"APPROVED"))).isInstanceOfSatisfying(ApiException.class,e->{assertThat(e.code).isEqualTo("SCENARIO_CONTROL_AT_SIMULATOR");assertThat(e.status).isEqualTo(400);});
            assertThat(cards.options("MOCK",type,terminal)).containsEntry("scenarioControl","SIMULATOR_GO");
        }
    }
    @Test void sourceOnlyNewFinancialRequestsRequirePreparedFixture(){
        for(String type:List.of("RETAIL","CASH","BALANCE_INQUIRY")){
            UUID terminal="CASH".equals(type)?atm:pos;
            assertThatThrownBy(()->service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK",type,source,terminal,"BALANCE_INQUIRY".equals(type)?null:"150000","VND",null,null)))
                .isInstanceOfSatisfying(ApiException.class,e->{assertThat(e.status).isEqualTo(422);assertThat(e.code).contains("CARD");});
        }
    }    @Test void durablePreparationUsesEachProcessingCodeAndBalanceNullAmount(){
        for(String type:List.of("RETAIL","CASH","BALANCE_INQUIRY")){
            UUID terminal="CASH".equals(type)?atm:pos;UUID id=service.create(user,UUID.randomUUID().toString(),request(type,terminal,card(type,terminal),null)).id();
            assertThat(worker.claim()).isEqualTo(id);
            var row=db.queryForMap("SELECT correlation_data,amount_minor,request_snapshot FROM transaction_executions WHERE id=?",id);
            var prepared=(Map<?,?>)service.decode(row.get("correlation_data"));
            var trace=(Map<?,?>)prepared.get("trace");var fields=(Map<?,?>)trace.get("fields");
            assertThat(trace.get("protocol")).isEqualTo("ACQ_ISO8583_LAB_V1");
            assertThat(fields.get("3")).isEqualTo("CASH".equals(type)?"010000":"BALANCE_INQUIRY".equals(type)?"300000":"000000");
            assertThat(fields.get("2")).isEqualTo("[REDACTED]");assertThat(fields.get("35")).isEqualTo("[REDACTED]");
            if("BALANCE_INQUIRY".equals(type)){assertThat(row.get("amount_minor")).isNull();assertThat(fields.get("4")).isEqualTo("000000000000");}
            finishAccepted();
        }
    }
    @Test void sameCardCannotBeConsumedByTwoDifferentKeys()throws Exception{
        var request=request("CASH",atm,card("CASH",atm),null);var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
        try{var futures=new ArrayList<Future<String>>();for(int i=0;i<2;i++)futures.add(pool.submit(()->{gate.await();try{service.create(user,UUID.randomUUID().toString(),request);return "CREATED";}catch(ApiException e){return e.code;}}));gate.countDown();
            var outcomes=new ArrayList<String>();for(var f:futures)outcomes.add(f.get(10,TimeUnit.SECONDS));assertThat(outcomes).containsExactlyInAnyOrder("CREATED","CARD_INPUT_ALREADY_USED");
        }finally{pool.shutdownNow();}
    }
}
