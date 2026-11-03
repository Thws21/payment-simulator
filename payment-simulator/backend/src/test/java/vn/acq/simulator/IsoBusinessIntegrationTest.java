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
    final UUID user=UUID.fromString("10000000-0000-0000-0000-000000000002"),source=UUID.fromString("20000000-0000-0000-0000-000000000101"),pos=UUID.fromString("40000000-0000-0000-0000-000000000101"),atm=UUID.fromString("40000000-0000-0000-0000-000000000012");
    @BeforeEach void bindings(){db.update("UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000012',message_template_version_id=CASE transaction_type WHEN 'RETAIL' THEN '70000000-0000-0000-0000-000000000012'::uuid WHEN 'CASH' THEN '70000000-0000-0000-0000-000000000013'::uuid ELSE '70000000-0000-0000-0000-000000000014'::uuid END WHERE environment='MOCK'");}
    UUID card(String type,UUID terminal){return (UUID)cards.prepare(user,new CardInputService.Input("MOCK",type,terminal,"MAGSTRIPE_FIXTURE",source,null,null,"NO_PIN")).get("cardInputId");}
    ExecutionService.Create request(String type,UUID terminal,UUID card,String scenario){return new ExecutionService.Create("MOCK",type,null,terminal,"BALANCE_INQUIRY".equals(type)?null:"150000","VND",null,null,card,scenario);}
    void denied(Runnable fn,String code){assertThatThrownBy(fn::run).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo(code));}
    @AfterEach void finishAccepted(){db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE delivery_status='ACCEPTED'");}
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
            denied(()->service.create(user,UUID.randomUUID().toString(),request(type,terminal,id,"APPROVED")),"RETAIL".equals(type)?"SCENARIO_NOT_SUPPORTED":"SCENARIO_CONTROL_AT_SIMULATOR");
            assertThat(cards.options("MOCK",type,terminal)).containsEntry("scenarioControl","SIMULATOR_GO");
        }
    }
    @Test void durablePreparationUsesEachProcessingCodeAndBalanceNullAmount(){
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
