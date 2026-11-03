package vn.acq.simulator;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import vn.acq.simulator.common.exception.ApiException;
import vn.acq.simulator.transaction.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties="acq.worker-enabled=false")
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class MockBusinessIntegrationTest {
    @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);r.add("spring.datasource.username",postgres::getUsername);r.add("spring.datasource.password",postgres::getPassword);
        r.add("acq.jwt-secret",()->"business-test-only-secret-with-at-least-32-bytes");r.add("acq.bootstrap-password",()->"BusinessOnly123!");
    }
    @Autowired ExecutionService service;
    @Autowired ExecutionWorker worker;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired vn.acq.simulator.cardinput.CardInputService cards;
    final UUID user=UUID.fromString("10000000-0000-0000-0000-000000000002");
    final UUID admin=UUID.fromString("10000000-0000-0000-0000-000000000001");
    final UUID source=UUID.fromString("20000000-0000-0000-0000-000000000101");
    final UUID atm=UUID.fromString("40000000-0000-0000-0000-000000000002");
    final UUID pos=UUID.fromString("40000000-0000-0000-0000-000000000101");
    ExecutionService.Create request(String type,String scenario){return new ExecutionService.Create("MOCK",type,source,"CASH".equals(type)?atm:pos,"CASH".equals(type)?"100000":null,"VND","MANUAL",null,null,scenario);}
    UUID create(String type,String scenario){UUID id=service.create(user,UUID.randomUUID().toString(),request(type,scenario)).id();worker.processNext();return id;}
    Map<String,Object> detail(UUID id){return service.detail(id,user,false);}
    UUID reverse(UUID original,String scenario){return service.reverse(user,UUID.randomUUID().toString(),original,new ExecutionService.Reversal("CASH".equals(detail(original).get("transactionType"))?"CASH_NOT_DISPENSED":"USER_REQUEST",scenario)).id();}
    void denied(Runnable action,String code){assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo(code));}
    @Test void cashApprovedDoesNotDispenseAndResultIsImmutable(){
        UUID id=create("CASH","APPROVED");var before=detail(id);
        assertThat(before.get("businessOutcome")).isEqualTo("APPROVED");assertThat(before.get("cashOutcome")).isEqualTo("NOT_ATTEMPTED");
        denied(()->reverse(id,"APPROVED"),"CASH_NOT_ELIGIBLE");
        service.recordCash(user,id,"FULL_DISPENSED");service.recordCash(user,id,"FULL_DISPENSED");
        denied(()->service.recordCash(user,id,"NOT_DISPENSED"),"CASH_OUTCOME_CONFLICT");
        denied(()->reverse(id,"APPROVED"),"CASH_NOT_ELIGIBLE");
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_events WHERE execution_id=? AND event_type='CASH_OUTCOME_RECORDED'",Integer.class,id)).isEqualTo(1);
    }
    @Test void cashNotDispensedReversalAcknowledgesWithoutOverwritingOriginal(){
        UUID original=create("CASH","APPROVED");service.recordCash(user,original,"NOT_DISPENSED");
        UUID reversal=reverse(original,"APPROVED");worker.processNext();
        assertThat(detail(reversal)).containsEntry("reversalOutcome","ACKNOWLEDGED").containsEntry("businessOutcome",null).containsEntry("originalExecutionId",original);
        assertThat(detail(original)).containsEntry("businessOutcome","APPROVED").containsEntry("cashOutcome","NOT_DISPENSED").containsEntry("reversalExecutionId",reversal);
        var rows=db.queryForList("SELECT connection_version_id,amount_minor,currency,source_profile_id,terminal_id FROM transaction_executions WHERE id IN (?,?)",original,reversal);
        assertThat(rows.get(0)).isEqualTo(rows.get(1));
        denied(()->reverse(original,"APPROVED"),"REVERSAL_EXISTS");
    }
    @Test void balancePositiveZeroInvalidAndOverflowAreDistinct(){
        for(String scenario:List.of("APPROVED","ZERO_BALANCE","MALFORMED_BALANCE","OVERFLOW_BALANCE","DECLINED")){
            UUID id=create("BALANCE_INQUIRY",scenario);var result=detail(id);
            List<?> observations=(List<?>)result.get("balanceObservations");
            assertThat(service.encode(result.get("timeline"))).doesNotContain("additionalAmounts");
            if(Set.of("APPROVED","ZERO_BALANCE").contains(scenario)){
                assertThat(result.get("balanceDataStatus")).isEqualTo("VALID");assertThat(observations).hasSize(2);
                if("ZERO_BALANCE".equals(scenario))assertThat(observations.toString()).contains("amountMinor=0");
            }else{
                assertThat(observations).isEmpty();
                assertThat(result.get("balanceDataStatus")).isEqualTo("DECLINED".equals(scenario)?"NOT_AVAILABLE":"OVERFLOW_BALANCE".equals(scenario)?"OVERFLOW":"INVALID");
            }
            assertThat(db.queryForObject("SELECT amount_minor FROM transaction_executions WHERE id=?",Long.class,id)).isNull();
            assertThat(result.get("businessOutcome")).isEqualTo("DECLINED".equals(scenario)?"DECLINED":"APPROVED");
        }
    }
    @Test void timeoutAndLateResponseNeverEnableCashPayoutOrAutomaticReversal(){
        for(String scenario:List.of("TIMEOUT","LATE","DECLINED","UNKNOWN")){
            UUID id=create("CASH",scenario);var result=detail(id);
            assertThat(result.get("cashOutcome")).isEqualTo("NOT_ATTEMPTED");
            denied(()->service.recordCash(user,id,"FULL_DISPENSED"),"CASH_OUTCOME_BLOCKED");
            denied(()->reverse(id,"APPROVED"),"ORIGINAL_NEEDS_REVIEW");
            assertThat(result.get("reversalExecutionId")).isNull();
            if("TIMEOUT".equals(scenario))assertThat(result).containsEntry("deliveryStatus","TIMED_OUT").containsEntry("businessOutcome","UNKNOWN");
            if("LATE".equals(scenario))assertThat(result.get("timedOutAt")).isNotNull();
            assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isEqualTo(1);
        }
    }
    @Test void reversalDeclineTimeoutAndLateKeepOriginalResult(){
        for(String scenario:List.of("DECLINED","TIMEOUT","LATE","UNKNOWN")){
            UUID original=create("BALANCE_INQUIRY","APPROVED");UUID id=reverse(original,scenario);worker.processNext();
            assertThat(detail(id).get("reversalOutcome")).isEqualTo("DECLINED".equals(scenario)?"REJECTED":"LATE".equals(scenario)?"ACKNOWLEDGED":"UNKNOWN");
            assertThat(detail(original).get("businessOutcome")).isEqualTo("APPROVED");
            denied(()->reverse(original,"APPROVED"),"REVERSAL_EXISTS");
            worker.processNext();assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isEqualTo(1);
        }
    }
    @Test void twoKeysCannotCreateTwoReversalsAndWinnerReplays(){
        UUID original=create("BALANCE_INQUIRY","APPROVED");var input=new ExecutionService.Reversal("USER_REQUEST","APPROVED");
        var gate=new CountDownLatch(1);var keys=List.of(UUID.randomUUID().toString(),UUID.randomUUID().toString());
        try(var pool=Executors.newFixedThreadPool(2)){
            List<Future<ExecutionService.Submission>> futures=new ArrayList<>();
            for(String key:keys)futures.add(pool.submit(()->{gate.await();try{return service.reverse(user,key,original,input);}catch(ApiException e){assertThat(e.code).isEqualTo("REVERSAL_EXISTS");return null;}}));
            gate.countDown();int winners=0;
            for(int i=0;i<2;i++){var result=futures.get(i).get(10,TimeUnit.SECONDS);if(result!=null){winners++;assertThat(service.reverse(user,keys.get(i),original,input).id()).isEqualTo(result.id());}}
            assertThat(winners).isEqualTo(1);
        }catch(Exception e){throw new AssertionError(e);}
        worker.processNext();assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions WHERE original_execution_id=?",Integer.class,original)).isEqualTo(1);
    }
    @Test void twoCashDeviceResultsCannotBothWin()throws Exception{
        UUID id=create("CASH","APPROVED");var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            List<Future<Boolean>> futures=new ArrayList<>();
            for(String outcome:List.of("FULL_DISPENSED","NOT_DISPENSED"))futures.add(pool.submit(()->{gate.await();try{service.recordCash(user,id,outcome);return true;}catch(ApiException e){assertThat(e.code).isEqualTo("CASH_OUTCOME_CONFLICT");return false;}}));
            gate.countDown();assertThat(List.of(futures.get(0).get(10,TimeUnit.SECONDS),futures.get(1).get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
        }
    }
    @Test void sourceAndTerminalValidationAndSendTimeRecheck(){
        var cash=request("CASH","APPROVED");
        denied(()->service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK","CASH",source,pos,"1000","VND",null,null)),"MASTER_DATA_UNAVAILABLE");
        denied(()->service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK","BALANCE_INQUIRY",source,pos,"0","VND",null,null)),"BALANCE_AMOUNT_NOT_ALLOWED");
        UUID id=service.create(user,UUID.randomUUID().toString(),cash).id();
        try{db.update("UPDATE terminals SET active=false WHERE id=?",atm);worker.processNext();assertThat(detail(id).get("deliveryStatus")).isEqualTo("FAILED_NOT_SENT");}
        finally{db.update("UPDATE terminals SET active=true WHERE id=?",atm);}
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isZero();
    }
    @Test void idempotencyHashIncludesScenarioAndReversalIntent(){
        String key=UUID.randomUUID().toString();var input=request("BALANCE_INQUIRY","APPROVED");
        UUID original=service.create(user,key,input).id();assertThat(service.create(user,key,input).id()).isEqualTo(original);
        denied(()->service.create(user,key,request("BALANCE_INQUIRY","DECLINED")),"IDEMPOTENCY_CONFLICT");worker.processNext();
        String reverseKey=UUID.randomUUID().toString();var reverse=new ExecutionService.Reversal("USER_REQUEST","APPROVED");
        UUID id=service.reverse(user,reverseKey,original,reverse).id();
        assertThat(service.reverse(user,reverseKey,original,reverse).created()).isFalse();
        denied(()->service.reverse(user,reverseKey,original,new ExecutionService.Reversal("USER_REQUEST","TIMEOUT")),"IDEMPOTENCY_CONFLICT");
        worker.processNext();assertThat(detail(id).get("reversalOutcome")).isEqualTo("ACKNOWLEDGED");
    }
    @Test void disabledTerminalDoesNotBlockCorrectiveReversal(){
        UUID original=create("CASH","APPROVED");service.recordCash(user,original,"NOT_DISPENSED");
        try{db.update("UPDATE terminals SET active=false WHERE id=?",atm);UUID reversal=reverse(original,"APPROVED");worker.processNext();assertThat(detail(reversal).get("reversalOutcome")).isEqualTo("ACKNOWLEDGED");}
        finally{db.update("UPDATE terminals SET active=true WHERE id=?",atm);}
    }
    @Test void rejectedUnknownAndUnsentCannotBeReversed(){
        for(String scenario:List.of("DECLINED","TIMEOUT","UNKNOWN")){
            UUID original=create("BALANCE_INQUIRY",scenario);denied(()->reverse(original,"APPROVED"),"ORIGINAL_NEEDS_REVIEW");
        }
        UUID original=service.create(user,UUID.randomUUID().toString(),request("BALANCE_INQUIRY","APPROVED")).id();
        denied(()->reverse(original,"APPROVED"),"ORIGINAL_NEEDS_REVIEW");worker.processNext();
        denied(()->service.reverse(user,UUID.randomUUID().toString(),original,new ExecutionService.Reversal("arbitrary reason","APPROVED")),"INVALID_REVERSAL_REASON");
    }
    @Test void recoveryDoesNotReplayReversalOrCash(){
        UUID original=create("BALANCE_INQUIRY","APPROVED");UUID reversal=reverse(original,"APPROVED");assertThat(worker.claim()).isEqualTo(reversal);
        worker.recover();worker.processNext();
        assertThat(detail(reversal).get("deliveryStatus")).isIn("SENT_UNKNOWN","TIMED_OUT");
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,reversal)).isEqualTo(1);
        assertThat(detail(original).get("businessOutcome")).isEqualTo("APPROVED");
        UUID cash=service.create(user,UUID.randomUUID().toString(),request("CASH","APPROVED")).id();
        assertThat(worker.claim()).isEqualTo(cash);worker.recover();worker.processNext();
        assertThat(detail(cash).get("deliveryStatus")).isIn("SENT_UNKNOWN","TIMED_OUT");
        assertThat(detail(cash).get("cashOutcome")).isEqualTo("NOT_ATTEMPTED");
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,cash)).isEqualTo(1);
    }
    String login(String username)throws Exception{
        return json.readTree(mvc.perform(post("/api/v1/auth/login").contentType("application/json").content(json.writeValueAsString(Map.of("username",username,"password","BusinessOnly123!"))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("accessToken").asText();
    }
    @Test void apiEnforcesOwnershipIncludingAdminReadOnlyActions()throws Exception{
        UUID id=create("CASH","APPROVED");String token=login("admin");
        mvc.perform(post("/api/v1/executions/"+id+"/cash-outcome").header("Authorization","Bearer "+token).contentType("application/json").content("{\"cashOutcome\":\"NOT_DISPENSED\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/executions/"+id+"/reversals").header("Authorization","Bearer "+token).header("Idempotency-Key",UUID.randomUUID()).contentType("application/json").content("{\"reversalReason\":\"CASH_NOT_DISPENSED\"}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/executions/"+id).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(jsonPath("$.actions.recordCashOutcome.allowed").value(false));
        String tester=login("tester");
        mvc.perform(post("/api/v1/executions/"+id+"/cash-outcome").header("Authorization","Bearer "+tester).contentType("application/json").content("{\"cashOutcome\":\"NOT_DISPENSED\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/v1/executions/"+id+"/reversals").header("Authorization","Bearer "+tester).header("Idempotency-Key",UUID.randomUUID()).contentType("application/json").content("{\"reversalReason\":\"CASH_NOT_DISPENSED\"}")).andExpect(status().isAccepted());worker.processNext();
    }
    @Test void newBusinessCannotUseNapasWithoutSecurityProviders(){
        UUID binding=db.queryForObject("SELECT connection_version_id FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='CASH'",UUID.class);
        try{db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000006' WHERE environment='MOCK' AND transaction_type='CASH'");
            denied(()->service.create(user,UUID.randomUUID().toString(),request("CASH","APPROVED")),"SECURITY_PROVIDER_REQUIRED");
        }finally{db.update("UPDATE active_configuration_bindings SET connection_version_id=? WHERE environment='MOCK' AND transaction_type='CASH'",binding);}
    }
    @Test void balanceResponseDuplicateDoesNotDuplicateObservations(){
        UUID id=create("BALANCE_INQUIRY","APPROVED");
        var response=Map.<String,Object>of("protocol","MOCK_JSON","responseCode","MOCK_APPROVED","businessOutcome","APPROVED","additionalAmounts","0002704C0002500000000001704C000300000000");
        worker.complete(id,response);assertThat((List<?>)detail(id).get("balanceObservations")).hasSize(2);
        assertThat(detail(id).get("reviewStatus")).isEqualTo("NONE");
        var changed=new HashMap<String,Object>(response);changed.put("additionalAmounts","0002704C0000000000000001704C000000000000");
        worker.complete(id,changed);assertThat(detail(id).get("reviewStatus")).isEqualTo("REQUIRED");
        assertThat((List<?>)detail(id).get("balanceObservations")).hasSize(2);
        worker.complete(id,Map.of("protocol","MOCK_JSON","responseCode","MOCK_DECLINED","businessOutcome","DECLINED"));
        assertThat(detail(id).get("businessOutcome")).isEqualTo("APPROVED");assertThat(detail(id).get("reviewStatus")).isEqualTo("REQUIRED");
    }
    @Test void reversalUsesOriginalPreparedCardReferenceWithoutReusingOneTimeInput(){
        var prepared=cards.prepare(user,new vn.acq.simulator.cardinput.CardInputService.Input("MOCK","RETAIL",pos,"MANUAL_PAN",null,"9999990000000014","3012","NO_PIN"));
        UUID original=service.create(user,UUID.randomUUID().toString(),new ExecutionService.Create("MOCK","RETAIL",null,pos,"12345","VND",null,null,(UUID)prepared.get("cardInputId"))).id();
        worker.processNext();UUID reversal=reverse(original,"APPROVED");worker.processNext();
        assertThat(detail(reversal).get("reversalOutcome")).isEqualTo("ACKNOWLEDGED");
        var row=db.queryForMap("SELECT source_profile_id,card_input_id FROM transaction_executions WHERE id=?",reversal);
        assertThat(row.get("source_profile_id")).isNull();assertThat(row.get("card_input_id")).isNull();
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions WHERE card_input_id=?",Integer.class,prepared.get("cardInputId"))).isEqualTo(1);
    }
    @Test void closedKeyCannotCreateReversal(){
        UUID original=create("BALANCE_INQUIRY","APPROVED");String key=UUID.randomUUID().toString();service.closeSubmission(user,key);
        denied(()->service.reverse(user,key,original,new ExecutionService.Reversal("USER_REQUEST","APPROVED")),"SUBMISSION_CLOSED");
        assertThat(detail(original).get("reversalExecutionId")).isNull();
    }
    @Test void bindingChangeDoesNotChangeAcceptedExecutionOrReversalConnection(){
        UUID original=service.create(user,UUID.randomUUID().toString(),request("BALANCE_INQUIRY","APPROVED")).id();
        UUID version=db.queryForObject("SELECT connection_version_id FROM transaction_executions WHERE id=?",UUID.class,original);
        try{
            db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000001' WHERE environment='MOCK' AND transaction_type='BALANCE_INQUIRY'");
            worker.processNext();UUID reversal=reverse(original,"APPROVED");worker.processNext();
            assertThat(db.queryForObject("SELECT connection_version_id FROM transaction_executions WHERE id=?",UUID.class,reversal)).isEqualTo(version);
            assertThat(detail(original).get("requestSnapshot").toString()).contains(version.toString());
        }finally{db.update("UPDATE active_configuration_bindings SET connection_version_id=? WHERE environment='MOCK' AND transaction_type='BALANCE_INQUIRY'",version);}
    }
    @Test void originalConflictAndLateReversalResponseHaveIndependentEvidence(){
        UUID original=create("BALANCE_INQUIRY","APPROVED");UUID reversal=reverse(original,"TIMEOUT");
        worker.complete(original,Map.of("protocol","MOCK_JSON","responseCode","MOCK_DECLINED","businessOutcome","DECLINED"));
        worker.processNext();assertThat(detail(reversal).get("reversalOutcome")).isEqualTo("UNKNOWN");
        worker.complete(reversal,Map.of("protocol","MOCK_JSON","responseCode","MOCK_APPROVED","reversalOutcome","ACKNOWLEDGED"));
        assertThat(detail(reversal).get("lateResponseReceivedAt")).isNotNull();
        assertThat(detail(reversal).get("timedOutAt")).isNotNull();
        assertThat(detail(original)).containsEntry("businessOutcome","APPROVED").containsEntry("reviewStatus","REQUIRED");
        assertThat(detail(original).get("reversalExecutionId")).isEqualTo(reversal);
    }
}
