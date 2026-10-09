package vn.acq.simulator;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@AutoConfigureMockMvc
class RetailIntegrationTest {
    // PostgreSQL thật trong container riêng; Flyway chạy V1, V2, V3 cho từng bộ test.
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
    @Autowired ExecutionService service;
    @Autowired ExecutionWorker worker;
    @AfterAll static void stopWorker(@Autowired ExecutionWorker worker) { worker.stop(); }
    String token;
    final String source="20000000-0000-0000-0000-000000000001";
    final String terminal="40000000-0000-0000-0000-000000000001";
    @BeforeEach void login() throws Exception {
        token=loginAs("tester");
    }
    String loginAs(String username)throws Exception{
        return read(mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content(json.writeValueAsString(Map.of("username",username,"password","IntegrationOnly123!"))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("accessToken").asText();
    }
    JsonNode read(String text)throws Exception{return json.readTree(text);}
    Map<String,Object> body(String amount){return new LinkedHashMap<>(Map.of("environment","MOCK","transactionType","RETAIL",
        "sourceProfileId",source,"terminalId",terminal,"amountMinor",amount,"currency","VND"));}
    JsonNode submit(String key,Map<String,Object> body,int status)throws Exception{
        return read(mvc.perform(post("/api/v1/executions").header("Authorization","Bearer "+token)
            .header("Idempotency-Key",key).contentType("application/json").content(json.writeValueAsString(body)))
            .andExpect(status().is(status)).andReturn().getResponse().getContentAsString());
    }
    @Test void loginIgnoresSurroundingUsernameWhitespaceButPreservesPassword()throws Exception{
        for(String username:List.of("admin","admin "," admin ","\tadmin\n")) {
            mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content(json.writeValueAsString(Map.of("username",username,"password","IntegrationOnly123!"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.username").value("admin"))
                .andExpect(jsonPath("$.user.id").value("10000000-0000-0000-0000-000000000001"));
        }
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content(json.writeValueAsString(Map.of("username","admin ","password","IntegrationOnly123! "))))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("INVALID_PASSWORD_FORMAT"));
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content(json.writeValueAsString(Map.of("username","   ","password","IntegrationOnly123!"))))
            .andExpect(status().isBadRequest());
    }
    @Test void retailEndToEndAndReplay()throws Exception{
        String key=UUID.randomUUID().toString();String id=submit(key,body("500000"),202).get("executionId").asText();
        JsonNode completed=null;
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(System.nanoTime()<deadline){
            completed=read(mvc.perform(get("/api/v1/executions/"+id).header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            if("APPROVED".equals(completed.path("businessOutcome").asText()))break;
            Thread.sleep(100);
        }
        assertThat(completed.path("businessOutcome").asText()).isEqualTo("APPROVED");
        assertThat(completed.path("responseCode").asText()).isEqualTo("MOCK_APPROVED");
        assertThat(completed.path("timeline").size()).isGreaterThanOrEqualTo(3);
        assertThat(submit(key,body("500000"),200).get("executionId").asText()).isEqualTo(id);
        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,UUID.fromString(id))).isEqualTo(1);
        mvc.perform(post("/api/v1/executions/resolve").header("Authorization","Bearer "+token).header("Idempotency-Key",key))
            .andExpect(status().isOk()).andExpect(jsonPath("$.executionId").value(id));
        submit(key,body("500001"),409);
    }
    @Test void demoAssetsArePublicButExecutionDataRequiresLogin()throws Exception{
        mvc.perform(get("/index.html")).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("ACQ")));
        mvc.perform(get("/demo.js")).andExpect(status().isOk());
        mvc.perform(get("/demo.css")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/executions")).andExpect(status().isUnauthorized());
    }
    @Test void validationRejectsOverflowAndIdentityInjection()throws Exception{
        submit(UUID.randomUUID().toString(),body("9223372036854775808"),400);
        submit(UUID.randomUUID().toString(),body("0"),400);
        var forged=body("1000");forged.put("requested_by",source);
        submit(UUID.randomUUID().toString(),forged,400);
        var way4=body("1000");way4.put("environment","WAY4");
        submit(UUID.randomUUID().toString(),way4,422);
    }
    @Test void replayStillWorksAfterProfileDisabled()throws Exception{
        String key=UUID.randomUUID().toString();String id=submit(key,body("12345"),202).get("executionId").asText();
        try{
            db.update("UPDATE test_profiles SET active=false WHERE id=?",UUID.fromString(source));
            assertThat(submit(key,body("12345"),200).get("executionId").asText()).isEqualTo(id);
            submit(UUID.randomUUID().toString(),body("12345"),422);
        }finally{db.update("UPDATE test_profiles SET active=true WHERE id=?",UUID.fromString(source));}
    }
    @Test void ownerScopeAndResolveAreReadOnly()throws Exception{
        String key=UUID.randomUUID().toString();String id=submit(key,body("2000"),202).get("executionId").asText();
        UUID other=UUID.randomUUID();
        db.update("INSERT INTO app_users(id,username,password_hash,role) SELECT ?,? ,password_hash,'TESTER' FROM app_users WHERE username='tester'",other,"other-"+other);
        token=loginAs("other-"+other);
        mvc.perform(get("/api/v1/executions/"+id).header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        int count=db.queryForObject("SELECT count(*) FROM transaction_executions",Integer.class);
        mvc.perform(post("/api/v1/executions/resolve").header("Authorization","Bearer "+token).header("Idempotency-Key",key))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("SUBMISSION_NOT_FOUND_YET"));
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions",Integer.class)).isEqualTo(count);
        mvc.perform(get("/api/v1/admin/config-bindings/originals").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
    }
    @Test void recoveryDoesNotResendUncertainExecution()throws Exception{
        worker.stop();
        try {
            UUID user=db.queryForObject("SELECT id FROM app_users WHERE username='tester'",UUID.class);
            var request=new ExecutionService.Create("MOCK","RETAIL",UUID.fromString(source),UUID.fromString(terminal),"45678","VND","MANUAL",null);
            UUID id=service.create(user,UUID.randomUUID().toString(),request).id();
            // Mô phỏng đã nhận quyền gửi rồi tiến trình mất trước khi ghi phản hồi.
            db.update("UPDATE transaction_executions SET delivery_status='SENDING',business_outcome='UNKNOWN',send_started_at=now(),response_deadline_at=now()+interval '30 seconds' WHERE id=?",id);
            db.update("INSERT INTO send_attempts(execution_id) VALUES (?)",id);
            worker.recover();
            worker.tick();
            assertThat(db.queryForObject("SELECT delivery_status FROM transaction_executions WHERE id=?",String.class,id)).isEqualTo("SENT_UNKNOWN");
            assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isEqualTo(1);
            assertThat(db.queryForObject("SELECT count(*) FROM messages WHERE execution_id=?",Integer.class,id)).isZero();
        } finally { worker.recover(); }
    }
    @Test void concurrentRequestsProduceOneExecution()throws Exception{
        UUID user=db.queryForObject("SELECT id FROM app_users WHERE username='tester'",UUID.class);
        String key=UUID.randomUUID().toString();
        var request=new ExecutionService.Create("MOCK","RETAIL",UUID.fromString(source),UUID.fromString(terminal),"34567","VND","MANUAL",null);
        try(var pool=Executors.newFixedThreadPool(6)){
            var latch=new CountDownLatch(1);
            List<Future<ExecutionService.Submission>> futures=new ArrayList<>();
            for(int i=0;i<6;i++)futures.add(pool.submit(()->{latch.await();return service.create(user,key,request);}));
            latch.countDown();
            List<ExecutionService.Submission> results=new ArrayList<>();
            for(var f:futures)results.add(f.get(10,TimeUnit.SECONDS));
            assertThat(results.stream().map(ExecutionService.Submission::id).distinct().count()).isEqualTo(1);
            assertThat(results.stream().filter(ExecutionService.Submission::created).count()).isEqualTo(1);
        }
    }
}
