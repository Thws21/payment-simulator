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
    @Autowired vn.acq.simulator.transaction.ExecutionJournal journal;
    @Autowired vn.acq.simulator.transaction.ExecutionRepository repository;
    @Autowired org.springframework.transaction.support.TransactionTemplate transactions;
    @Autowired vn.acq.simulator.cardinput.CardPayloadCipher cardCipher;
    @Autowired vn.acq.simulator.cardinput.CardInputService cards;
    static final LabTcpPeer defaultPeer=new LabTcpPeer();
    final Map<String,String> preparedRequests=new HashMap<>();
    @AfterAll static void stopWorker(@Autowired ExecutionWorker worker) { worker.stop(); defaultPeer.close(); }
    @AfterEach void drainAcceptedFixtures(){
        synchronized(worker){
            // Test chỉ đọc/idempotency có thể để intent chưa xử lý; chạy lifecycle trước test TCP kế tiếp.
            int pending=db.queryForObject("SELECT count(*) FROM transaction_executions WHERE delivery_status='ACCEPTED'",Integer.class);
            for(int i=0;i<pending;i++)worker.processNext();
            assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions WHERE delivery_status='ACCEPTED'",Integer.class)).isZero();
        }
    }
    String token;
    final String source="20000000-0000-0000-0000-000000000101";
    final String terminal="40000000-0000-0000-0000-000000000101";
    @BeforeEach void login() throws Exception {
        synchronized(worker){defaultPeer.bind(db);}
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
        body=new LinkedHashMap<>(body);
        if(body.containsKey("sourceProfileId")&&!body.containsKey("cardInputId") && (status<300||preparedRequests.containsKey(token+key))){
            String cacheKey=token+key;
            if(!preparedRequests.containsKey(cacheKey)){
                String card=prepareSource(Map.of("environment","MOCK","transactionType","RETAIL","terminalId",body.get("terminalId"),"captureMode","MAGSTRIPE_FIXTURE","sourceProfileId",body.get("sourceProfileId"),"pinMode","NO_PIN"),201).path("cardInputId").asText();
                preparedRequests.put(cacheKey,card);
            }
            body.remove("sourceProfileId");body.put("cardInputId",preparedRequests.get(cacheKey));
        }
        return read(mvc.perform(post("/api/v1/executions").header("Authorization","Bearer "+token)
            .header("Idempotency-Key",key).contentType("application/json").content(json.writeValueAsString(body)))
            .andExpect(status().is(status)).andReturn().getResponse().getContentAsString());
    }
    ExecutionService.Create fixtureRequest(UUID actor,String amount){
        UUID card=(UUID)cards.prepare(actor,new vn.acq.simulator.cardinput.CardInputService.Input("MOCK","RETAIL",UUID.fromString(terminal),"MAGSTRIPE_FIXTURE",UUID.fromString(source),null,null,"NO_PIN")).get("cardInputId");
        return new ExecutionService.Create("MOCK","RETAIL",null,UUID.fromString(terminal),amount,"VND",null,null,card);
    }
    Map<String,Object> fixtureSource(){return new LinkedHashMap<>(Map.of("environment","MOCK","transactionType","RETAIL","terminalId",terminal,"captureMode","MAGSTRIPE_FIXTURE","sourceProfileId",source,"pinMode","NO_PIN"));}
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
    UUID submitPersistent()throws Exception{
        String pos="40000000-0000-0000-0000-000000000101";
        var input=Map.<String,Object>of("environment","MOCK","transactionType","RETAIL","terminalId",pos,"captureMode","MAGSTRIPE_FIXTURE",
            "sourceProfileId","20000000-0000-0000-0000-000000000101","pinMode","NO_PIN");
        var request=preparedBody(prepareSource(input,201).path("cardInputId").asText());request.put("terminalId",pos);
        return UUID.fromString(submit(UUID.randomUUID().toString(),request,202).path("executionId").asText());
    }
    UUID persistentVersion(int port,int timeout,int versionNumber){
        UUID version=UUID.randomUUID();
        db.update("""
            INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
            SELECT ?,profile_id,environment,?,settings||jsonb_build_object('port',?,'responseTimeoutMs',?),created_by
            FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000006'
            """,version,versionNumber,port,timeout);
        db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id='70000000-0000-0000-0000-000000000005' WHERE environment='MOCK' AND transaction_type='RETAIL'",version);
        return version;
    }
    static vn.acq.simulator.iso8583.IsoMessage persistentResponse(vn.acq.simulator.iso8583.IsoMessage request,String code){
        Map<Integer,String> response=new TreeMap<>();
        for(int n:new int[]{2,3,4,7,11,12,13,18,32,37,41,49})response.put(n,request.text(n));
        response.put(5,request.text(4));response.put(9,"00000001");response.put(15,request.text(13));
        if("00".equals(code))response.put(38,"LAB001");response.put(39,code);response.put(50,"704");
        response.put(63,"LAB0"+request.text(37));response.put(102,"00".equals(code)?"9999990000000001":"0");
        return vn.acq.simulator.iso8583.IsoMessage.text("0210",response,true);
    }
    @Test void activePersistentBindingConnectsBeforeFirstExecution()throws Exception{
        synchronized(worker){
            var binding=db.queryForMap("SELECT * FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL'");
            try(var server=new java.net.ServerSocket(0)){
                server.setSoTimeout(5000);
                UUID version=persistentVersion(server.getLocalPort(),3000,201);
                worker.refreshConnections();
                try(var socket=server.accept()){
                    socket.setSoTimeout(100);
                    assertThatThrownBy(()->socket.getInputStream().read()).isInstanceOf(java.net.SocketTimeoutException.class);
                    assertThat(db.queryForObject("SELECT count(*) FROM transaction_executions WHERE connection_version_id=?",Integer.class,version)).isZero();
                }
            }finally{
                db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",binding.get("connection_version_id"),binding.get("message_template_version_id"));
            }
        }
    }
    @Test void persistentLateReorderedDuplicateConflictAndRecoveryAreAtomic()throws Exception{
        synchronized(worker){
            var binding=db.queryForMap("SELECT * FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL'");
            var release=new CountDownLatch(1);var readBoth=new CountDownLatch(1);
            try(var server=new java.net.ServerSocket(0);var peer=Executors.newSingleThreadExecutor()){
                UUID version=persistentVersion(server.getLocalPort(),3000,200);
                var task=peer.submit(()->{try(var socket=server.accept()){
                    socket.setSoTimeout(5000);var codec=new vn.acq.simulator.iso8583.NapasCodec();
                    var first=codec.decodeBody(vn.acq.simulator.iso8583.IsoFraming.readBody(socket.getInputStream()));
                    var second=codec.decodeBody(vn.acq.simulator.iso8583.IsoFraming.readBody(socket.getInputStream()));
                    readBoth.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("release timeout");
                    for(var response:List.of(persistentResponse(second,"00"),persistentResponse(first,"00"),persistentResponse(first,"00"),persistentResponse(first,"05")))
                        socket.getOutputStream().write(codec.encodeFrame(response));
                    // Frame hoàn chỉnh nhưng body hỏng phải được lưu, không áp dụng lên execution.
                    socket.getOutputStream().write("0020xxxxxxxxxxxxxxxxxxxx".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                }return null;});
                UUID first=submitPersistent();worker.tick();UUID second=submitPersistent();worker.tick();
                assertThat(readBoth.await(5,TimeUnit.SECONDS)).isTrue();
                worker.recover();
                assertThat(db.queryForObject("SELECT delivery_status FROM transaction_executions WHERE id=?",String.class,first)).isEqualTo("SENT_UNKNOWN");
                // Cho đủ thời gian tạo hai nguồn thẻ khi CI đang tải; vẫn kiểm tra recovery trước deadline.
                Thread.sleep(3100);worker.tick();
                assertThat(db.queryForObject("SELECT delivery_status FROM transaction_executions WHERE id=?",String.class,first)).isEqualTo("TIMED_OUT");
                release.countDown();task.get(5,TimeUnit.SECONDS);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                while(System.nanoTime()<deadline&&db.queryForObject("SELECT count(*) FROM message_processing_events p JOIN messages m ON m.id=p.message_id WHERE m.connection_version_id=?",Integer.class,version)<5)Thread.sleep(20);
                for(UUID id:List.of(first,second)){
                    var detail=service.detail(id,UUID.fromString("10000000-0000-0000-0000-000000000002"),false);
                    assertThat(detail.get("businessOutcome")).isEqualTo("APPROVED");assertThat(detail.get("lateResponseReceivedAt")).isNotNull();
                    assertThat(detail.get("timedOutAt")).isNotNull();
                    assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,id)).isEqualTo(1);
                    assertThat(db.queryForMap("SELECT correlation_data FROM transaction_executions WHERE id=?",id).toString()).doesNotContain("9999990000000014");
                }
                assertThat(db.queryForList("SELECT result FROM message_processing_events WHERE execution_id=?",String.class,first)).containsExactly("APPLIED","DUPLICATE","CONFLICT");
                assertThat(db.queryForObject("SELECT count(*) FROM messages WHERE connection_version_id=? AND parse_status='INVALID'",Integer.class,version)).isEqualTo(1);
            }finally{
                release.countDown();
                db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",binding.get("connection_version_id"),binding.get("message_template_version_id"));
            }
        }
    }
    @Test void napasRetailTwoExecutionsKeepPinnedConfigAndRedactedEvidence()throws Exception{
        synchronized(worker){
            var binding=db.queryForMap("SELECT * FROM active_configuration_bindings WHERE environment='MOCK' AND transaction_type='RETAIL'");
            java.net.ServerSocket server=new java.net.ServerSocket(0);int port=server.getLocalPort();
            Process go=null;java.util.concurrent.ExecutorService peer=null;java.util.concurrent.Future<?> peerTask=null;
            String goBinary=System.getProperty("acq.test.goMock","");
            if(!goBinary.isEmpty()){
                server.close();
                go=new ProcessBuilder(goBinary,"-addr","127.0.0.1:"+port,"-profile","napas-retail-v1").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                boolean ready=false;
                for(int i=0;i<100;i++){try(var probe=new java.net.Socket("127.0.0.1",port)){ready=true;break;}catch(java.io.IOException e){Thread.sleep(50);}}
                assertThat(ready).isTrue();
            }else{
                peer=Executors.newSingleThreadExecutor();
                peerTask=peer.submit(()->{for(int i=0;i<2;i++)try(var socket=server.accept()){
                    socket.setSoTimeout(5000);var codec=new vn.acq.simulator.iso8583.NapasCodec();
                    var request=codec.decodeBody(vn.acq.simulator.iso8583.IsoFraming.readBody(socket.getInputStream()));
                    vn.acq.simulator.retail.NapasRetailProfile.validateRequest(request);
                    Map<Integer,String> response=new TreeMap<>();
                    for(int n:new int[]{2,3,4,7,11,12,13,18,32,37,41,49})response.put(n,request.text(n));
                    response.put(5,request.text(4));response.put(9,"00000001");response.put(15,request.text(13));response.put(38,"LAB001");
                    response.put(39,"00");response.put(50,"704");response.put(63,"LAB0"+request.text(37));response.put(102,"9999990000000001");
                    socket.getOutputStream().write(codec.encodeFrame(vn.acq.simulator.iso8583.IsoMessage.text("0210",response,true)));
                }return null;});
            }
            try{
                UUID version=UUID.randomUUID();
                db.update("""
                    INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
                    SELECT ?,profile_id,environment,100,settings||jsonb_build_object('port',?::int),created_by
                    FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000004'
                    """,version,port);
                String pos="40000000-0000-0000-0000-000000000101";
                for(int i=0;i<2;i++){
                    db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id='70000000-0000-0000-0000-000000000005' WHERE environment='MOCK' AND transaction_type='RETAIL'",version);
                    var options=read(mvc.perform(get("/api/v1/master-data/card-options").param("environment","MOCK").param("transactionType","RETAIL").param("terminalId",pos).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
                    assertThat(options.path("captureModes").get(0).path("allowed").asBoolean()).isFalse();
                    if(i==0){
                        assertThat(submit(UUID.randomUUID().toString(),body("150000"),422).path("errorCode").asText()).isEqualTo("NAPAS_CARD_SOURCE_REQUIRED");
                        String manualCard=prepareSource(manualSource(),201).path("cardInputId").asText();
                        assertThat(submit(UUID.randomUUID().toString(),preparedBody(manualCard),422).path("errorCode").asText()).isEqualTo("NAPAS_CARD_SOURCE_REQUIRED");
                        var legacyInput=Map.<String,Object>of("environment","MOCK","transactionType","RETAIL","terminalId","40000000-0000-0000-0000-000000000001","captureMode","MAGSTRIPE_FIXTURE","sourceProfileId","20000000-0000-0000-0000-000000000101","pinMode","NO_PIN");
                        String legacyCard=prepareSource(legacyInput,201).path("cardInputId").asText();
                        var legacyRequest=preparedBody(legacyCard);legacyRequest.put("terminalId","40000000-0000-0000-0000-000000000001");
                        assertThat(submit(UUID.randomUUID().toString(),legacyRequest,422).path("errorCode").asText()).isEqualTo("NAPAS_TERMINAL_CONFIGURATION");
                    }
                    var input=Map.<String,Object>of("environment","MOCK","transactionType","RETAIL","terminalId",pos,"captureMode","MAGSTRIPE_FIXTURE","sourceProfileId","20000000-0000-0000-0000-000000000101","pinMode","NO_PIN");
                    String card=prepareSource(input,201).path("cardInputId").asText();
                    var request=preparedBody(card);request.put("terminalId",pos);String key=UUID.randomUUID().toString();
                    String id=submit(key,request,202).path("executionId").asText();
                    // Đổi binding trước I/O; execution đã nhận vẫn phải dùng phiên bản TCP đã chụp.
                    db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",binding.get("connection_version_id"),binding.get("message_template_version_id"));
                    worker.tick();
                    var detail=read(mvc.perform(get("/api/v1/executions/"+id).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
                    assertThat(detail.path("businessOutcome").asText()).isEqualTo("APPROVED");
                    assertThat(detail.path("deliveryStatus").asText()).isEqualTo("RESPONSE_RECEIVED");
                    assertThat(submit(key,request,200).path("executionId").asText()).isEqualTo(id);worker.tick();
                    UUID execution=UUID.fromString(id);
                    assertThat(db.queryForObject("SELECT count(*) FROM send_attempts WHERE execution_id=?",Integer.class,execution)).isEqualTo(1);
                    assertThat(db.queryForObject("SELECT count(*) FROM messages WHERE execution_id=?",Integer.class,execution)).isEqualTo(2);
                    String evidence=detail+db.queryForList("SELECT redacted_fields FROM messages WHERE execution_id=?",execution).toString()+db.queryForMap("SELECT correlation_data FROM transaction_executions WHERE id=?",execution);
                    assertThat(evidence).doesNotContain("9999990000000014","9999990000000001","3012101","encrypted_payload");
                    assertThat(evidence).contains("NAPAS_RETAIL_V1","REDACTED");
                }
                if(peerTask!=null)peerTask.get(5,TimeUnit.SECONDS);
                UUID secured=UUID.randomUUID();
                db.update("""
                    INSERT INTO connection_versions(id,profile_id,environment,version_no,settings,created_by)
                    SELECT ?,profile_id,environment,101,settings||'{"requiresMac":true}'::jsonb,created_by
                    FROM connection_versions WHERE id='60000000-0000-0000-0000-000000000004'
                    """,secured);
                db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id='70000000-0000-0000-0000-000000000005' WHERE environment='MOCK' AND transaction_type='RETAIL'",secured);
                assertThat(submit(UUID.randomUUID().toString(),body("150000"),422).path("errorCode").asText()).isEqualTo("SECURITY_PROVIDER_REQUIRED");
            }finally{
                db.update("UPDATE active_configuration_bindings SET connection_version_id=?,message_template_version_id=? WHERE environment='MOCK' AND transaction_type='RETAIL'",binding.get("connection_version_id"),binding.get("message_template_version_id"));
                server.close();if(peer!=null)peer.shutdownNow();if(go!=null){go.destroy();go.waitFor(5,TimeUnit.SECONDS);}
            }
        }
    }
    @Test void fixturePayloadIsEncryptedAndExecutionOnlyReturnsMaskedSource()throws Exception{
        var prepared=prepareSource(fixtureSource(),201);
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
        assertThat(detail.path("requestSnapshot").path("source").path("captureMode").asText()).isEqualTo("MAGSTRIPE_FIXTURE");
        assertThat(detail.toString()).doesNotContain("9999990000000014","encrypted_payload","expiryYymm","track2");
        assertThat(db.queryForMap("SELECT source_profile_id,card_input_id FROM transaction_executions WHERE id=?",UUID.fromString(id)))
            .containsEntry("source_profile_id",UUID.fromString(source)).containsEntry("card_input_id",card);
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
        String card=prepareSource(fixtureSource(),201).path("cardInputId").asText();
        var request=preparedBody(card);
        request.put("terminalId","40000000-0000-0000-0000-000000000102");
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
        String card=prepareSource(fixtureSource(),201).path("cardInputId").asText();
        var ambiguous=preparedBody(card);ambiguous.put("sourceProfileId",source);
        submit(UUID.randomUUID().toString(),ambiguous,400);
    }
    @Test void twoKeysCannotConsumeOneCardInputTwice()throws Exception{
        UUID card=UUID.fromString(prepareSource(fixtureSource(),201).path("cardInputId").asText());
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
        assertThat(completed.path("responseCode").asText()).isEqualTo("00");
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
        for(String route:List.of("/pos","/pos/retail","/pos/balance","/atm","/atm/cash","/atm/balance","/atm/mini-statement","/admin/executions/demo"))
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
            var request=fixtureRequest(user,"45678");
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
        var request=fixtureRequest(user,"34567");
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
    @Test void executionAndAllEvidenceRollbackTogether(){
        synchronized(worker){
            UUID user=db.queryForObject("SELECT id FROM app_users WHERE username='tester'",UUID.class);
            String key=UUID.randomUUID().toString();
            var request=fixtureRequest(user,"12345");
            UUID[] execution={null};
            assertThatThrownBy(()->transactions.executeWithoutResult(status->{
                execution[0]=service.create(user,key,request).id();
                var row=repository.owned(execution[0],user,false).getFirst();
                UUID version=(UUID)row.get("connection_version_id");
                repository.start(execution[0],3000,false);
                journal.outbound(version,execution[0],Map.of("mti","0200"));
                UUID message=journal.inbound(version,execution[0],java.time.Instant.now(),Map.of("mti","0210"),"VALID");
                journal.processed(message,execution[0],"APPLIED");
                journal.event(execution[0],"RESPONSE_RECEIVED",Map.of());
                throw new IllegalStateException("rollback-evidence");
            })).isInstanceOf(IllegalStateException.class).hasMessage("rollback-evidence");
            for(String table:List.of("transaction_executions","send_attempts","messages","message_processing_events","transaction_events")){
                String column=table.equals("transaction_executions")?"id":"execution_id";
                assertThat(db.queryForObject("SELECT count(*) FROM "+table+" WHERE "+column+"=?",Integer.class,execution[0])).as(table).isZero();
            }
            // Rollback giải phóng khóa: client vẫn có thể gửi lại đúng ý định ban đầu.
            assertThat(service.create(user,key,request).created()).isTrue();
        }
    }
    @Test void closingKeyAndAuditRollbackTogether(){
        UUID user=db.queryForObject("SELECT id FROM app_users WHERE username='tester'",UUID.class);
        String key=UUID.randomUUID().toString();
        assertThatThrownBy(()->transactions.executeWithoutResult(status->{
            service.closeSubmission(user,key);
            throw new IllegalStateException("rollback-close");
        })).isInstanceOf(IllegalStateException.class).hasMessage("rollback-close");
        assertThat(repository.closed(user,key)).isFalse();
        assertThat(db.queryForObject("SELECT count(*) FROM admin_audit_events WHERE actor_id=? AND redacted_changes->>'idempotencyKey'=?",Integer.class,user,key)).isZero();
    }
    @Test void journalRejectsWritesOutsideLifecycleTransaction(){
        assertThatThrownBy(()->journal.event(UUID.randomUUID(),"ACCEPTED",Map.of()))
            .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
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
        try(var pool=Executors.newFixedThreadPool(2)){
            for(int i=0;i<5;i++){
                var request=fixtureRequest(user,"150000");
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
            assertThat(db.queryForList("SELECT id,delivery_status FROM transaction_executions WHERE delivery_status='ACCEPTED' ORDER BY accepted_at"))
                .as("TCP fixture requires no accepted intent leaked by an earlier test").isEmpty();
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
                            UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000012',
                            message_template_version_id='70000000-0000-0000-0000-000000000012'
                            WHERE environment='MOCK' AND transaction_type='RETAIL'
                            """);
                        worker.tick();
                        assertThat(db.queryForObject("SELECT delivery_status FROM transaction_executions WHERE id=?",String.class,UUID.fromString(id)))
                            .as("new TCP intent after one worker step")
                            .isNotEqualTo("ACCEPTED");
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
                    UPDATE active_configuration_bindings SET connection_version_id='60000000-0000-0000-0000-000000000012',
                    message_template_version_id='70000000-0000-0000-0000-000000000012'
                    WHERE environment='MOCK' AND transaction_type='RETAIL'
                    """);
            }
        }
    }
}
