package vn.acq.simulator.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties="acq.worker-enabled=false")
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class SubmissionServiceTest {
    @Container static PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",postgres::getJdbcUrl);
        r.add("spring.datasource.username",postgres::getUsername);
        r.add("spring.datasource.password",postgres::getPassword);
        r.add("acq.jwt-secret",()->"integration-only-secret-at-least-32-bytes-long");
        r.add("acq.bootstrap-password",()->"IntegrationOnly123!");
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate transactions;
    @Autowired vn.acq.simulator.cardinput.CardInputService cards;
    final Map<String,UUID> inputs=new ConcurrentHashMap<>();
    String token; String testerToken;
    @BeforeEach void login()throws Exception{token=loginAs("tester");testerToken=token;}
    String loginAs(String actor)throws Exception{
        return json.readTree(mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content(json.writeValueAsString(Map.of("username",actor,"password","IntegrationOnly123!"))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("accessToken").asText();
    }
    Map<String,Object> body(String amount){
        UUID actor=UUID.fromString(token.equals(testerToken)?"10000000-0000-0000-0000-000000000002":"10000000-0000-0000-0000-000000000001");
        UUID card=inputs.computeIfAbsent(token+":"+amount,k->(UUID)cards.prepare(actor,new vn.acq.simulator.cardinput.CardInputService.Input("MOCK","RETAIL",UUID.fromString("40000000-0000-0000-0000-000000000101"),"MAGSTRIPE_FIXTURE",UUID.fromString("20000000-0000-0000-0000-000000000101"),null,null,"NO_PIN")).get("cardInputId"));
        return Map.of("environment","MOCK","transactionType","RETAIL","cardInputId",card,"terminalId","40000000-0000-0000-0000-000000000101","amountMinor",amount,"currency","VND");
    }
    JsonNode submit(String key,String amount,int expected)throws Exception{
        return json.readTree(mvc.perform(post("/api/v1/executions").header("Authorization","Bearer "+token)
            .header("Idempotency-Key",key).contentType("application/json").content(json.writeValueAsString(body(amount))))
            .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString());
    }
    JsonNode resolve(String key,int expected)throws Exception{
        var response=mvc.perform(get("/api/v1/submissions/{key}",key).header("Authorization","Bearer "+token))
            .andExpect(status().is(expected));
        if(expected==200)response.andExpect(header().string("Cache-Control","no-store"));
        return json.readTree(response.andReturn().getResponse().getContentAsString());
    }
    long executionCount(String key){return db.queryForObject("SELECT count(*) FROM transaction_executions WHERE idempotency_key=?",Long.class,key);}
    Map<String,Long> counts(){
        var counts=new LinkedHashMap<String,Long>();
        for(String table:List.of("transaction_executions","closed_submission_keys","send_attempts","messages",
            "message_processing_events","transaction_events","admin_audit_events","balance_observations"))
            counts.put(table,db.queryForObject("SELECT count(*) FROM "+table,Long.class));
        return counts;
    }
    // PostgreSQL từ chối cả UPDATE không đổi giá trị; số hàng kiểm tra thêm không tạo attempt/event/journal.
    void readOnly(Callable<Void> action){
        var before=counts();
        transactions.executeWithoutResult(status->{
            db.execute("SET TRANSACTION READ ONLY");
            try{action.call();}catch(Exception e){throw new RuntimeException(e);}
        });
        assertThat(counts()).isEqualTo(before);
    }
    @Test void sameKeyDifferentAmountConflicts()throws Exception{
        String key=UUID.randomUUID().toString();
        String id=submit(key,"150000",202).path("executionId").asText();
        assertThat(submit(key,"150001",409).path("errorCode").asText()).isEqualTo("IDEMPOTENCY_CONFLICT");
        assertThat(submit(key,"150000",200).path("executionId").asText()).isEqualTo(id);
        assertThat(executionCount(key)).isEqualTo(1);
    }
    @Test void concurrentSameBodyCreatesOneExecution()throws Exception{
        String key=UUID.randomUUID().toString();
        try(var pool=Executors.newFixedThreadPool(6)){
            var gate=new CountDownLatch(1);
            var futures=new ArrayList<Future<JsonNode>>();
            for(int i=0;i<6;i++)futures.add(pool.submit(()->{
                gate.await();
                var response=mvc.perform(post("/api/v1/executions").header("Authorization","Bearer "+token)
                    .header("Idempotency-Key",key).contentType("application/json").content(json.writeValueAsString(body("250000")))).andReturn().getResponse();
                assertThat(response.getStatus()).isIn(200,202);
                return json.readTree(response.getContentAsString());
            }));
            gate.countDown();
            var ids=new HashSet<String>();
            for(var future:futures)ids.add(future.get(10,TimeUnit.SECONDS).path("executionId").asText());
            assertThat(ids).hasSize(1);
            assertThat(executionCount(key)).isEqualTo(1);
            assertThat(db.queryForObject("SELECT count(*) FROM transaction_events WHERE execution_id=? AND event_type='ACCEPTED'",Long.class,UUID.fromString(ids.iterator().next()))).isEqualTo(1);
        }
    }
    @Test void lostHttpResponseResolvesCommittedReferenceWithoutIoOrWrites()throws Exception{
        String key=UUID.randomUUID().toString();
        // Bỏ phản hồi POST như client mất HTTP; chỉ phục hồi bằng key đã xác nhận.
        submit(key,"350000",202);
        var stored=db.queryForMap("SELECT id,accepted_at,version,delivery_status,request_snapshot FROM transaction_executions WHERE idempotency_key=?",key);
        assertThat(stored.get("delivery_status")).isEqualTo("ACCEPTED");
        assertThat(stored.get("request_snapshot")).isNotNull();
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_events WHERE execution_id=? AND event_type='ACCEPTED'",Long.class,stored.get("id"))).isEqualTo(1);
        readOnly(()->{
            var reference=resolve(key.toUpperCase(Locale.ROOT),200);
            assertThat(reference.fieldNames()).toIterable().containsExactlyInAnyOrder("executionId","acceptedAt","version");
            assertThat(reference.path("executionId").asText()).isEqualTo(stored.get("id").toString());
            assertThat(reference.path("acceptedAt").asText()).isEqualTo(((java.sql.Timestamp)stored.get("accepted_at")).toInstant().toString());
            assertThat(reference.path("version").asLong()).isEqualTo(((Number)stored.get("version")).longValue());
            assertThat(resolve(key,200)).isEqualTo(reference);
            return null;
        });
        for(String table:List.of("send_attempts","messages","message_processing_events"))
            assertThat(db.queryForObject("SELECT count(*) FROM "+table+" WHERE execution_id=?",Long.class,stored.get("id"))).as(table).isZero();
        // Revision do server tăng khi trạng thái đổi; reference vẫn chỉ tới execution ban đầu.
        db.update("UPDATE transaction_executions SET review_status='REQUIRED' WHERE id=?",stored.get("id"));
        readOnly(()->{
            var updated=resolve(key,200);
            assertThat(updated.path("executionId").asText()).isEqualTo(stored.get("id").toString());
            assertThat(updated.path("version").asLong()).isEqualTo(((Number)stored.get("version")).longValue()+1);
            return null;
        });
    }
    @Test void missingReadDoesNotCloseKeyOrBlockLaterAcceptance()throws Exception{
        String key=UUID.randomUUID().toString();
        readOnly(()->{assertThat(resolve(key,404).path("errorCode").asText()).isEqualTo("SUBMISSION_NOT_FOUND_YET");return null;});
        assertThat(executionCount(key)).isZero();
        String id=submit(key,"450000",202).path("executionId").asText();
        assertThat(resolve(key,200).path("executionId").asText()).isEqualTo(id);
    }
    @Test void keysRemainActorScopedEvenForAdmin()throws Exception{
        String key=UUID.randomUUID().toString();
        String testerToken=token;
        String testerId=submit(key,"550000",202).path("executionId").asText();
        token=loginAs("admin");
        readOnly(()->{resolve(key,404);return null;});
        String adminId=submit(key,"550001",202).path("executionId").asText();
        assertThat(adminId).isNotEqualTo(testerId);
        assertThat(resolve(key,200).path("executionId").asText()).isEqualTo(adminId);
        token=testerToken;
        assertThat(resolve(key,200).path("executionId").asText()).isEqualTo(testerId);
        assertThat(executionCount(key)).isEqualTo(2);
    }
    @Test void closedAndMalformedKeysAreReadOnlyAndClosedScopeIsPreserved()throws Exception{
        String key=UUID.randomUUID().toString();
        mvc.perform(post("/api/v1/executions/close-submission").header("Authorization","Bearer "+token)
            .header("Idempotency-Key",key)).andExpect(status().isOk());
        readOnly(()->{
            assertThat(resolve(key,410).path("errorCode").asText()).isEqualTo("SUBMISSION_CLOSED");
            assertThat(resolve("invalid-key",400).path("errorCode").asText()).isEqualTo("INVALID_IDEMPOTENCY_KEY");
            return null;
        });
        assertThat(submit(key,"650000",409).path("errorCode").asText()).isEqualTo("SUBMISSION_CLOSED");
        token=loginAs("admin");
        resolve(key,404);
        submit(key,"650000",202);
    }
    @Test void submissionLookupRequiresAuthenticatedCurrentlyActiveActor()throws Exception{
        String key=UUID.randomUUID().toString();
        submit(key,"750000",202);
        mvc.perform(get("/api/v1/submissions/{key}",key)).andExpect(status().isUnauthorized());
        try{
            db.update("UPDATE app_users SET active=false WHERE username='tester'");
            assertThat(resolve(key,401).path("errorCode").asText()).isEqualTo("USER_DISABLED");
        }finally{db.update("UPDATE app_users SET active=true WHERE username='tester'");}
    }
}
