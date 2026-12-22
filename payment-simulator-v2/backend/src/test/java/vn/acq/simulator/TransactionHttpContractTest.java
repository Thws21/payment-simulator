package vn.acq.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import vn.acq.simulator.card.dto.TestCardRequest;
import vn.acq.simulator.card.service.TestCardService;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.merchant.dto.MerchantRequest;
import vn.acq.simulator.merchant.service.MerchantService;
import vn.acq.simulator.terminal.dto.CreateTerminalRequest;
import vn.acq.simulator.terminal.service.TerminalService;
import vn.acq.simulator.transaction.port.ConnectionReadiness;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"acq.worker.enabled=false","acq.napas.auto-connect-on-startup=false","acq.napas.host=","acq.management.enabled=false","acq.management.bind-address=127.0.0.1","acq.management.allow-container-bind=false"})
@Testcontainers
class TransactionHttpContractTest {
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_transaction_http_v2");
    static final String KEY=CardPayloadCipherTest.key();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().split("\\?",2)[0]);p.add("spring.datasource.username",POSTGRES::getUsername);
        p.add("spring.datasource.password",POSTGRES::getPassword);p.add("acq.database-name",POSTGRES::getDatabaseName);p.add("acq.card-key", () -> KEY);
        p.add("acq.iso.acquirer-id", () -> "999999");
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder passwords;
    @Autowired MerchantService merchants;
    @Autowired TerminalService terminals;
    @Autowired TestCardService cards;
    @MockitoBean ConnectionReadiness readiness;
    @MockitoBean vn.acq.simulator.transaction.service.ReversalPolicy reversalPolicy;
    @Autowired vn.acq.simulator.transaction.service.TransactionLifecycleService lifecycle;
    UUID pos,card;
    @Test void assignmentApiEnforcesAdminCsrfAndCardUseOnNormalTransactionRoute() throws Exception {
        String path="/test-cards/"+card+"/assignment";
        UUID otherId=jdbc.queryForObject("SELECT id FROM users WHERE username='other'",UUID.class);
        var input=Map.of("testerId",otherId.toString());
        assertEquals(403,send(tester,"PUT",path,null,input,true).statusCode());
        assertEquals(403,send(admin,"PUT",path,null,input,false).statusCode());
        assertEquals(400,send(admin,"PUT",path,null,Map.of(),true).statusCode());
        assertEquals(200,send(admin,"PUT",path,null,input,true).statusCode());
        assertEquals(404,send(tester,"GET","/test-cards/"+card,null,null,false).statusCode());
        assertEquals(200,send(other,"GET","/test-cards/"+card,null,null,false).statusCode());
        assertEquals(403,send(admin,"POST","/transactions",UUID.randomUUID().toString(),body(),true).statusCode());
        assertEquals(403,send(tester,"POST","/transactions",UUID.randomUUID().toString(),body(),true).statusCode());
        assertEquals(202,send(other,"POST","/transactions",UUID.randomUUID().toString(),body(),true).statusCode());
        var revoke=new HashMap<String,Object>();revoke.put("testerId",null);
        assertEquals(200,send(admin,"PUT",path,null,revoke,true).statusCode());
    }
    HttpClient tester,other,admin;
    @BeforeEach void seed() throws Exception {
        jdbc.execute("TRUNCATE users,merchants,stan_counters CASCADE");org.mockito.Mockito.when(readiness.ready()).thenReturn(true);
        UUID adminId=UUID.randomUUID();String hash=passwords.encode("password123");
        for(String username:List.of("admin","tester","other")) jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,?,?,?,?)",
            "admin".equals(username)?adminId:UUID.randomUUID(),username,username,hash,"admin".equals(username)?"ADMIN":"TESTER");
        var actor=new Actor(adminId,"ADMIN");UUID merchant=merchants.create(actor,new MerchantRequest("123456789012345","Shop","5411","Hanoi",null)).id();
        pos=terminals.create(actor,new CreateTerminalRequest("POS","POS","12345678",merchant,null,null,null,"Hanoi")).id();
        card=cards.create(actor,new TestCardRequest("Shared",CardDatabaseTest.PAN,CardDatabaseTest.EXPIRY,CardDatabaseTest.TRACK,null)).id();
        cards.assign(actor,card,jdbc.queryForObject("SELECT id FROM users WHERE username='tester'",UUID.class));
        tester=login("tester");other=login("other");admin=login("admin");
    }
    HttpClient login(String username) throws Exception {
        var browser=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        assertEquals(200,send(browser,"POST","/auth/login",null,Map.of("username",username,"password","password123"),true).statusCode());return browser;
    }
    String csrf(HttpClient browser) throws Exception {
        return json.readTree(send(browser,"GET","/auth/csrf",null,null,false).body()).at("/data/token").asText();
    }
    HttpResponse<String> send(HttpClient browser,String method,String path,String key,Object body,boolean useCsrf) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(15)).header("Accept-Language","en");
        if(key!=null) request.header("Idempotency-Key",key);if(useCsrf) request.header("X-CSRF-TOKEN",csrf(browser));
        if(body!=null) request.header("Content-Type","application/json");
        request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        return browser.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    Map<String,Object> body() { return Map.of("transactionType","RETAIL","terminalId",pos.toString(),"testCardId",card.toString(),"amountMinor","10000"); }
    void approve(UUID id) throws Exception {
        var context=json.readTree(send(tester,"GET","/transactions/"+id,null,null,false).body()).at("/data/isoContext");
        var now=java.time.Instant.now();var token=lifecycle.claim(id).orElseThrow().dispatchToken();lifecycle.beginSend(id,token,Map.of(),now);
        lifecycle.apply(id,new vn.acq.simulator.transaction.port.ValidatedResponse(id,context.path("stan").asText(),context.path("rrn").asText(),"0210","00",vn.acq.simulator.transaction.port.ValidatedResponse.Outcome.APPROVED,null,Map.of(),"a".repeat(64)),now.plusMillis(1));
    }
    @Test void cashAndReviewRoutesEnforceOwnerCsrfAndCommonResponses() throws Exception {
        UUID adminId=jdbc.queryForObject("SELECT id FROM users WHERE username='admin'",UUID.class);
        UUID atm=terminals.create(new Actor(adminId,"ADMIN"),new CreateTerminalRequest("ATM","ATM","87654321",null,"Operator","123456789012345","6011","Hanoi")).id();
        var input=Map.of("transactionType","CASH","terminalId",atm.toString(),"testCardId",card.toString(),"amountMinor","10000");
        UUID id=UUID.fromString(json.readTree(send(tester,"POST","/transactions",UUID.randomUUID().toString(),input,true).body()).at("/data/transactionId").asText());approve(id);
        String path="/transactions/"+id+"/cash-result";var outcome=Map.of("cashOutcome","FULL_DISPENSED");
        assertEquals(403,send(admin,"POST",path,UUID.randomUUID().toString(),outcome,true).statusCode());assertEquals(404,send(other,"POST",path,UUID.randomUUID().toString(),outcome,true).statusCode());
        assertEquals(403,send(tester,"POST",path,UUID.randomUUID().toString(),outcome,false).statusCode());assertEquals(400,send(tester,"POST",path,null,outcome,true).statusCode());
        var recorded=send(tester,"POST",path,UUID.randomUUID().toString(),outcome,true);assertEquals(200,recorded.statusCode());assertEquals("CASH_RESULT_RECORDED",json.readTree(recorded.body()).path("code").asText());
        assertEquals("CASH_RESULT_ALREADY_RECORDED",json.readTree(send(tester,"POST",path,UUID.randomUUID().toString(),outcome,true).body()).path("code").asText());
        String review="/transactions/"+id+"/reviews";var note=Map.of("action","NOTE_ADDED","note","  Đã kiểm tra  ");
        assertEquals(403,send(tester,"POST",review,null,note,true).statusCode());assertEquals(403,send(admin,"POST",review,null,note,false).statusCode());
        var created=send(admin,"POST",review,null,note,true);assertEquals(201,created.statusCode());assertEquals("Đã kiểm tra",json.readTree(created.body()).at("/data/note").asText());
        assertEquals(409,send(admin,"POST",review,null,Map.of("action","MARKED_REVIEWED","note","Chưa required"),true).statusCode());
        assertEquals(400,send(admin,"POST",review,null,Map.of("action","NOTE_ADDED","note","   "),true).statusCode());
        var detail=json.readTree(send(tester,"GET","/transactions/"+id,null,null,false).body()).path("data");assertEquals(1,detail.path("reviews").size());assertFalse(detail.at("/allowedActions/confirmCashResult").asBoolean());
    }
    @Test void reversalRouteKeepsPolicyGateAndProvidesFrozenAcceptanceReplayAndAuthorizedConflict() throws Exception {
        UUID id=UUID.fromString(json.readTree(send(tester,"POST","/transactions",UUID.randomUUID().toString(),body(),true).body()).at("/data/transactionId").asText());approve(id);
        String path="/transactions/"+id+"/reversals",key=UUID.randomUUID().toString();var reason=Map.of("reason","Yêu cầu thủ công");
        assertEquals(422,send(tester,"POST",path,key,reason,true).statusCode());assertEquals(404,send(other,"POST",path,UUID.randomUUID().toString(),reason,true).statusCode());assertEquals(403,send(tester,"POST",path,key,reason,false).statusCode());
        assertEquals(400,send(tester,"POST",path,key,Map.of("reason","x","amountMinor","1"),true).statusCode());
        org.mockito.Mockito.when(reversalPolicy.verifiedFor(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any())).thenReturn(true);
        var accepted=send(tester,"POST",path,key,reason,true);assertEquals(202,accepted.statusCode());var data=json.readTree(accepted.body()).path("data");String child=data.path("transactionId").asText();
        var replay=send(tester,"POST",path,key,reason,true);assertEquals(200,replay.statusCode());assertEquals("REVERSAL_ALREADY_ACCEPTED",json.readTree(replay.body()).path("code").asText());assertEquals(data,json.readTree(replay.body()).path("data"));
        var conflict=send(tester,"POST",path,UUID.randomUUID().toString(),reason,true);assertEquals(409,conflict.statusCode());assertEquals(child,json.readTree(conflict.body()).at("/details/reversalTransactionId").asText());
        assertEquals(404,send(other,"POST",path,UUID.randomUUID().toString(),reason,true).statusCode());
    }
    @Test void acceptanceRetryResolveAndReadOwnershipUseApprovedEnvelope() throws Exception {
        String key=UUID.randomUUID().toString();var accepted=send(tester,"POST","/transactions",key,body(),true);
        assertEquals(202,accepted.statusCode());var data=json.readTree(accepted.body());assertEquals("TRANSACTION_ACCEPTED",data.path("code").asText());
        String id=data.at("/data/transactionId").asText();assertEquals("10000",data.at("/data/amountMinor").asText());
        assertEquals("NOT_EVALUATED",data.at("/data/businessOutcome").asText());
        org.mockito.Mockito.when(readiness.ready()).thenReturn(false);
        var replay=send(tester,"POST","/transactions",key,body(),true);assertEquals(200,replay.statusCode());assertEquals("TRANSACTION_ALREADY_ACCEPTED",json.readTree(replay.body()).path("code").asText());
        assertEquals(id,json.readTree(replay.body()).at("/data/transactionId").asText());
        assertEquals(200,send(tester,"GET","/submissions/"+key,null,null,false).statusCode());
        assertEquals(404,send(admin,"GET","/submissions/"+key,null,null,false).statusCode());
        var detail=send(tester,"GET","/transactions/"+id,null,null,false);assertEquals(200,detail.statusCode());
        var view=json.readTree(detail.body()).path("data");assertTrue(view.path("lastEventId").isTextual());assertTrue(view.path("timeline").isArray());assertTrue(view.path("messages").isArray());
        assertFalse(detail.body().contains(CardDatabaseTest.PAN));assertFalse(detail.body().contains("dispatchToken"));
        assertEquals(404,send(other,"GET","/transactions/"+id,null,null,false).statusCode());assertEquals(200,send(admin,"GET","/transactions/"+id,null,null,false).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM send_attempts",Integer.class));
        assertEquals("no-store",detail.headers().firstValue("Cache-Control").orElseThrow());
    }
    @Test void missingKeyUnknownFiltersAndRawCardInputAreRejected() throws Exception {
        var missing=send(tester,"POST","/transactions",null,body(),true);assertEquals(400,missing.statusCode());assertEquals("INVALID_REQUEST",json.readTree(missing.body()).path("code").asText());
        assertEquals(403,send(tester,"POST","/transactions",UUID.randomUUID().toString(),body(),false).statusCode());
        var raw=new HashMap<>(body());raw.put("pan",CardDatabaseTest.PAN);
        var response=send(tester,"POST","/transactions",UUID.randomUUID().toString(),raw,true);assertEquals(400,response.statusCode());assertFalse(response.body().contains(CardDatabaseTest.PAN));
        assertEquals(400,send(tester,"GET","/transactions?requestedBy="+UUID.randomUUID(),null,null,false).statusCode());
        assertEquals(400,send(tester,"GET","/transactions?size=101",null,null,false).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM transactions",Integer.class));
    }
    @Test void newRequestWhileDisconnectedIs503AndDifferentBodyIs409() throws Exception {
        String key=UUID.randomUUID().toString();assertEquals(202,send(tester,"POST","/transactions",key,body(),true).statusCode());
        var different=new HashMap<>(body());different.put("amountMinor","20000");
        assertEquals(409,send(tester,"POST","/transactions",key,different,true).statusCode());
        org.mockito.Mockito.when(readiness.ready()).thenReturn(false);
        assertEquals(503,send(tester,"POST","/transactions",UUID.randomUUID().toString(),body(),true).statusCode());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM transactions",Integer.class));
    }
    @Test void amountMinorMustBeAJsonString() throws Exception {
        var input=new HashMap<>(body());input.put("amountMinor",10000);
        assertEquals(400,send(tester,"POST","/transactions",UUID.randomUUID().toString(),input,true).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM transactions",Integer.class));
    }
}
