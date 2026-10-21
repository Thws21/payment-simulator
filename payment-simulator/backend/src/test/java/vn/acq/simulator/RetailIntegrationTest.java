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
    // PostgreSQL thật trong container riêng; Flyway chạy toàn bộ migration hiện có.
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
    @Autowired vn.acq.simulator.cardinput.CardPayloadCipher cardCipher;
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
    Map<String,Object> manualSource(){
        return new LinkedHashMap<>(Map.of("environment","MOCK","transactionType","RETAIL","terminalId",terminal,
            "captureMode","MANUAL_PAN","pan","9999990000000014","expiryYymm","3012","pinMode","NO_PIN"));
    }
    JsonNode prepareSource(Map<String,Object> input,int status)throws Exception{
        return read(mvc.perform(post("/api/v1/card-inputs").header("Authorization","Bearer "+token)
            .contentType("application/json").content(json.writeValueAsString(input)))
            .andExpect(status().is(status)).andReturn().getResponse().getContentAsString());
    }
    Map<String,Object> preparedBody(String id){
        var request=body("150000");request.remove("sourceProfileId");request.put("cardInputId",id);return request;
    }
    @Test void manualPanIsEncryptedAndExecutionOnlyReturnsMaskedSource()throws Exception{
        var prepared=prepareSource(manualSource(),201);
        assertThat(prepared.toString()).doesNotContain("9999990000000014","3012");
        UUID card=UUID.fromString(prepared.path("cardInputId").asText());
        byte[] encrypted=db.queryForObject("SELECT encrypted_payload FROM card_inputs WHERE id=?",byte[].class,card);
        assertThat(new String(encrypted,java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("9999990000000014");
        assertThat(cardCipher.decrypt(encrypted,"10000000-0000-0000-0000-000000000002:"+card)).contains("9999990000000014");
        assertThatThrownBy(()->cardCipher.decrypt(encrypted,"wrong-owner:"+card)).isInstanceOf(IllegalStateException.class);
        var result=submit(UUID.randomUUID().toString(),preparedBody(card.toString()),202);
        String id=result.path("executionId").asText();
        JsonNode detail=null;
        for(int i=0;i<70;i++){
            detail=read(mvc.perform(get("/api/v1/executions/"+id).header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            if("RESPONSE_RECEIVED".equals(detail.path("deliveryStatus").asText()))break;
            Thread.sleep(100);
        }
        assertThat(detail.path("businessOutcome").asText()).isEqualTo("APPROVED");
        assertThat(detail.path("requestSnapshot").path("source").path("captureMode").asText()).isEqualTo("MANUAL_PAN");
        assertThat(detail.toString()).doesNotContain("9999990000000014","encrypted_payload","expiryYymm","track2");
        assertThat(db.queryForMap("SELECT source_profile_id,card_input_id FROM transaction_executions WHERE id=?",UUID.fromString(id)))
            .containsEntry("source_profile_id",null).containsEntry("card_input_id",card);
    }
    @Test void fixtureIsSingleUseButSameKeyReplaySurvivesExpiry()throws Exception{
        var input=manualSource();input.remove("pan");input.remove("expiryYymm");
        input.put("captureMode","MAGSTRIPE_FIXTURE");input.put("sourceProfileId","20000000-0000-0000-0000-000000000101");
        String card=prepareSource(input,201).path("cardInputId").asText();
        var request=preparedBody(card);String key=UUID.randomUUID().toString();
        String id=submit(key,request,202).path("executionId").asText();
        db.update("UPDATE card_inputs SET created_at=now()-interval '2 hours',expires_at=now()-interval '1 hour' WHERE id=?",UUID.fromString(card));
        assertThat(submit(key,request,200).path("executionId").asText()).isEqualTo(id);
        assertThat(submit(UUID.randomUUID().toString(),request,409).path("errorCode").asText()).isEqualTo("CARD_INPUT_ALREADY_USED");
        assertThat(db.queryForObject("SELECT source_profile_id FROM transaction_executions WHERE id=?",UUID.class,UUID.fromString(id)))
            .isEqualTo(UUID.fromString("20000000-0000-0000-0000-000000000101"));
    }
    @Test void expiredOwnedAndTerminalBoundInputsAreEnforced()throws Exception{
        String card=prepareSource(manualSource(),201).path("cardInputId").asText();
        var request=preparedBody(card);
        request.put("terminalId","40000000-0000-0000-0000-000000000101");
        assertThat(submit(UUID.randomUUID().toString(),request,422).path("errorCode").asText()).isEqualTo("CARD_INPUT_CONTEXT_MISMATCH");
        request.put("terminalId",terminal);
        String tester=token;token=loginAs("admin");
        assertThat(submit(UUID.randomUUID().toString(),request,404).path("errorCode").asText()).isEqualTo("CARD_INPUT_NOT_FOUND");
        token=tester;
        db.update("UPDATE card_inputs SET created_at=now()-interval '2 hours',expires_at=now()-interval '1 hour' WHERE id=?",UUID.fromString(card));
        assertThat(submit(UUID.randomUUID().toString(),request,422).path("errorCode").asText()).isEqualTo("CARD_INPUT_EXPIRED");
    }
    @Test void cardOptionsAndInvalidCapturePinCombinationsAreCheckedByBackend()throws Exception{
        var options=read(mvc.perform(get("/api/v1/master-data/card-options?environment=MOCK&transactionType=RETAIL&terminalId="+terminal)
            .header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(options.path("profiles").size()).isEqualTo(5);
        assertThat(options.path("captureModes").get(2).path("allowed").asBoolean()).isFalse();
        assertThat(options.toString()).doesNotContain("9999990000000014","track2","credentialRef");
        var input=manualSource();input.put("pan","9999990000000015");prepareSource(input,400);
        input=manualSource();input.put("expiryYymm","0012");prepareSource(input,400);
        input=manualSource();input.put("pinMode","ONLINE_PIN");prepareSource(input,422);
        input=manualSource();input.put("captureMode","ICC_FIXTURE");prepareSource(input,422);
        input=manualSource();input.put("sourceProfileId",source);prepareSource(input,400);
        input=manualSource();input.put("pin","123456");prepareSource(input,400);
        String card=prepareSource(manualSource(),201).path("cardInputId").asText();
        var ambiguous=preparedBody(card);ambiguous.put("sourceProfileId",source);
        submit(UUID.randomUUID().toString(),ambiguous,400);
    }
    @Test void twoKeysCannotConsumeOneCardInputTwice()throws Exception{
        UUID card=UUID.fromString(prepareSource(manualSource(),201).path("cardInputId").asText());
        var request=new ExecutionService.Create("MOCK","RETAIL",null,UUID.fromString(terminal),"150000","VND",null,null,card);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            List<Future<String>> results=new ArrayList<>();
            for(int i=0;i<2;i++)results.add(pool.submit(()->{
                start.await();
                try{service.create(UUID.fromString("10000000-0000-0000-0000-000000000002"),UUID.randomUUID().toString(),request);return "CREATED";}
                catch(ApiException e){return e.code;}
            }));
            start.countDown();
            assertThat(List.of(results.get(0).get(10,TimeUnit.SECONDS),results.get(1).get(10,TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder("CREATED","CARD_INPUT_ALREADY_USED");
        }
        assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions WHERE card_input_id=?",Integer.class,card)).isEqualTo(1);
    }
    @Test void sharedDatasetIsLinkedUsableAndDoesNotExposeCredentials()throws Exception{
        // Đối chiếu catalog với PostgreSQL thật để phát hiện seed bị lệch reference hoặc định danh.
        JsonNode catalog;
        try(var input=getClass().getResourceAsStream("/fixtures/payment-v1.json")){
            assertThat(input).isNotNull();
            catalog=json.readTree(input);
        }
        assertThat(catalog.path("cards").size()).isEqualTo(5);
        for(JsonNode card:catalog.path("cards")){
            var profile=db.queryForMap("SELECT credential_ref,masked_identifier FROM test_profiles WHERE id=?",
                UUID.fromString(card.path("sourceProfileId").asText()));
            assertThat(profile.get("credential_ref")).isEqualTo(card.path("credentialRef").asText());
            assertThat(profile.get("masked_identifier")).isEqualTo(card.path("maskedPan").asText());
        }
        assertThat(db.queryForObject("""
            SELECT count(*) FROM terminals t
            JOIN merchants m ON m.id=t.merchant_id AND m.environment=t.environment
            JOIN merchant_settlement_accounts a ON a.merchant_id=m.id AND a.environment=m.environment
            WHERE t.code LIKE 'PAYMENT-V1-%' AND t.active AND m.active AND a.active
                AND a.is_default AND a.currency='VND'
            """,Integer.class)).isEqualTo(10);
        for(JsonNode terminalData:catalog.path("terminals")){
            var row=db.queryForMap("SELECT communication_code FROM terminals WHERE id=?",
                UUID.fromString(terminalData.path("id").asText()));
            assertThat(row.get("communication_code")).isEqualTo(terminalData.path("wireTerminalId").asText());
        }
        // Danh mục công khai chỉ trả dữ liệu đã che; fixture đầy đủ không được đi qua API này.
        String profiles=mvc.perform(get("/api/v1/master-data/profiles?environment=MOCK")
            .header("Authorization","Bearer "+token)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(profiles).doesNotContain("credentialRef","credential_ref","track2","encryptedPinBlock");
        for(JsonNode card:catalog.path("cards"))assertThat(profiles).doesNotContain(card.path("pan").asText());
        var request=body("150000");
        request.put("sourceProfileId",catalog.path("cards").get(0).path("sourceProfileId").asText());
        request.put("terminalId",catalog.path("terminals").get(0).path("id").asText());
        submit(UUID.randomUUID().toString(),request,202);
        // Database chặn tiền tệ khác VND và hai tài khoản mặc định cho cùng Merchant.
        assertThatThrownBy(()->db.update("UPDATE merchant_settlement_accounts SET currency='USD' WHERE code='PAYMENT-V1-A01'"))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(()->db.update("""
            INSERT INTO merchant_settlement_accounts(environment,merchant_id,code,bank_code,account_number,account_name,currency)
            SELECT environment,merchant_id,'TEST-DUPLICATE-DEFAULT',bank_code,'990099999999',account_name,currency
            FROM merchant_settlement_accounts WHERE code='PAYMENT-V1-A01'
            """)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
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
