package vn.acq.simulator;

import vn.acq.simulator.transaction.ExecutionService;
import vn.acq.simulator.transaction.ExecutionWorker;
import vn.acq.simulator.common.exception.ApiException;
import vn.acq.simulator.iso8583.codec.RetailIsoCodec;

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
        for(String route:List.of("/pos","/pos/retail","/mobile/retail","/admin/executions/demo"))
            mvc.perform(get(route)).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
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
    @Test void closeMissingSubmissionBlocksLateCreateAndSurvivesRepeatedClose()throws Exception{
        String key=UUID.randomUUID().toString();
        for(int i=0;i<2;i++)
            mvc.perform(post("/api/v1/executions/close-submission").header("Authorization","Bearer "+token)
                .header("Idempotency-Key",key)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED_WITHOUT_EXECUTION"));
        mvc.perform(post("/api/v1/executions/resolve").header("Authorization","Bearer "+token).header("Idempotency-Key",key))
            .andExpect(status().isGone()).andExpect(jsonPath("$.errorCode").value("SUBMISSION_CLOSED"));
        assertThat(submit(key,body("150000"),409).path("errorCode").asText()).isEqualTo("SUBMISSION_CLOSED");
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions WHERE idempotency_key=?",Integer.class,key)).isZero();
        // Cùng khóa của người khác không bị khép theo: phạm vi luôn là requested_by + key.
        token=loginAs("admin");
        submit(key,body("150000"),202);
    }
    @Test void closeDoesNotCancelExistingExecution()throws Exception{
        String key=UUID.randomUUID().toString();
        String id=submit(key,body("150000"),202).path("executionId").asText();
        mvc.perform(post("/api/v1/executions/close-submission").header("Authorization","Bearer "+token)
            .header("Idempotency-Key",key)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("EXECUTION_EXISTS"))
            .andExpect(jsonPath("$.executionId").value(id));
        assertThat(submit(key,body("150000"),200).path("executionId").asText()).isEqualTo(id);
    }
    @Test void createRacingCloseEitherReturnsExistingOrBlocksCreation()throws Exception{
        UUID user=db.queryForObject("SELECT id FROM app_users WHERE username='tester'",UUID.class);
        var request=new ExecutionService.Create("MOCK","RETAIL",UUID.fromString(source),UUID.fromString(terminal),"150000","VND","MANUAL",null);
        try(var pool=Executors.newFixedThreadPool(2)){
            for(int i=0;i<5;i++){
                String key=UUID.randomUUID().toString();
                var gate=new CountDownLatch(1);
                var create=pool.submit(()->{
                    gate.await();
                    try{return service.create(user,key,request).id();}
                    catch(ApiException e){assertThat(e.code).isEqualTo("SUBMISSION_CLOSED");return null;}
                });
                var close=pool.submit(()->{gate.await();return service.closeSubmission(user,key);});
                gate.countDown();
                UUID id=create.get(5,TimeUnit.SECONDS);
                var result=close.get(5,TimeUnit.SECONDS);
                if(id==null){
                    assertThat(result.get("status")).isEqualTo("CLOSED_WITHOUT_EXECUTION");
                    assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions WHERE requested_by=? AND idempotency_key=?",Integer.class,user,key)).isZero();
                }else{
                    assertThat(result.get("status")).isEqualTo("EXECUTION_EXISTS");
                    assertThat(result.get("executionId")).isEqualTo(id);
                    assertThat(db.queryForObject("SELECT count(*) FROM closed_submission_keys WHERE requested_by=? AND idempotency_key=?",Integer.class,user,key)).isZero();
                }
            }
        }
    }
    @Test void tcpRetailPersistsResultsAndDoesNotResend()throws Exception{
        // Giữ khóa worker để scheduler không lấy execution trước lúc test cấu hình socket.
        synchronized(worker){
            try {
                for(String scenario:List.of("00","05","91","TIMEOUT","MISMATCH")){
                    try(var listener=new java.net.ServerSocket(0);var pool=Executors.newSingleThreadExecutor()){
                        UUID config=UUID.randomUUID();
                        db.update("""
                            INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
                            VALUES (?,'50000000-0000-0000-0000-000000000003','MOCK',?,
                            ?::jsonb,'10000000-0000-0000-0000-000000000001')
                            """,config,100+List.of("00","05","91","TIMEOUT","MISMATCH").indexOf(scenario),
                            service.encode(Map.of("connector","ISO8583_TCP_LAB","host","127.0.0.1",
                                "port",listener.getLocalPort(),"timeoutMs",300)));
                        db.update("""
                            UPDATE active_configuration_bindings SET connection_version_id=?,
                            message_template_version_id='70000000-0000-0000-0000-000000000004'
                            WHERE environment='MOCK' AND transaction_type='RETAIL'
                            """,config);
                        var peer=pool.submit(()->{
                            listener.setSoTimeout(3000);
                            try(var socket=listener.accept()){
                                socket.setSoTimeout(2000);
                                int length=Integer.parseInt(new String(socket.getInputStream().readNBytes(4)));
                                var request=RetailIsoCodec.unpack(socket.getInputStream().readNBytes(length));
                                assertThat(request.fields().get(4)).isEqualTo("000015000000");
                                if(scenario.equals("TIMEOUT")) {Thread.sleep(600);return null;}
                                var fields=new TreeMap<>(request.fields());
                                fields.put(39,scenario.equals("MISMATCH")?"00":scenario);
                                if(scenario.equals("MISMATCH"))fields.put(37,"999999999999");
                                socket.getOutputStream().write(RetailIsoCodec.pack(new RetailIsoCodec.Message("0210",fields)));
                            }
                            return null;
                        });
                        String key=UUID.randomUUID().toString();
                        String id=submit(key,body("150000"),202).get("executionId").asText();
                        // Đổi binding sau khi tạo: execution vẫn phải gửi đến phiên bản đã chụp.
                        db.update("""
                            UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000001',
                            message_template_version_id='70000000-0000-0000-0000-000000000001'
                            WHERE environment='MOCK' AND transaction_type='RETAIL'
                            """);
                        worker.tick();
                        peer.get(4,TimeUnit.SECONDS);
                        var row=db.queryForMap("SELECT * FROM transaction_executions WHERE id=?",UUID.fromString(id));
                        assertThat(row.get("delivery_status")).isEqualTo(scenario.equals("TIMEOUT")?"TIMED_OUT":
                            scenario.equals("MISMATCH")?"SENT_UNKNOWN":"RESPONSE_RECEIVED");
                        assertThat(row.get("business_outcome")).isEqualTo(scenario.equals("00")?"APPROVED":scenario.equals("05")?"DECLINED":"UNKNOWN");
                        if(List.of("91","TIMEOUT","MISMATCH").contains(scenario))assertThat(row.get("review_status")).isEqualTo("REQUIRED");
                        assertThat(submit(key,body("150000"),200).get("executionId").asText()).isEqualTo(id);
                        worker.tick();
                        assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,UUID.fromString(id))).isEqualTo(1);
                    }
                }
            } finally {
                db.update("""
                    UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000001',
                    message_template_version_id='70000000-0000-0000-0000-000000000001'
                    WHERE environment='MOCK' AND transaction_type='RETAIL'
                    """);
            }
        }
    }
}
