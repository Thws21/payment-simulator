package vn.acq.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"acq.worker.enabled=false","acq.napas.auto-connect-on-startup=false","acq.napas.host=","acq.management.enabled=false","acq.management.bind-address=127.0.0.1","acq.management.allow-container-bind=false"})
@Testcontainers
class AuthRuntimeTest {
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_auth_test_v2");
    static final String CARD_KEY=CardPayloadCipherTest.key();
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().split("\\?",2)[0]);
        properties.add("spring.datasource.username",POSTGRES::getUsername);
        properties.add("spring.datasource.password",POSTGRES::getPassword);
        properties.add("acq.database-name",POSTGRES::getDatabaseName);
        properties.add("acq.card-key", () -> CARD_KEY);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired vn.acq.simulator.transaction.port.ConnectionReadiness connectionReadiness;
    UUID userId;
    @BeforeEach void seed() {
        jdbc.execute("TRUNCATE users CASCADE");
        userId=UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,'Tester','Người kiểm thử',?,'TESTER')",userId,passwords.encode("password123"));
    }
    HttpClient browser() { return HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5))
        .cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build(); }
    HttpResponse<String> send(HttpClient client,String method,String path,String token,Object body) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1"+path))
            .timeout(java.time.Duration.ofSeconds(15)).header("Accept-Language","vi");
        if(token!=null) request.header("X-CSRF-TOKEN",token);
        if(body!=null) request.header("Content-Type","application/json");
        request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        return client.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    String csrf(HttpClient browser) throws Exception { return json.readTree(send(browser,"GET","/auth/csrf",null,null).body()).at("/data/token").asText(); }
    void login(HttpClient browser) throws Exception {
        var result=send(browser,"POST","/auth/login",csrf(browser),Map.of("username","Tester","password","password123"));
        assertEquals(200,result.statusCode());
        String cookie=result.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(cookie.contains("HttpOnly")); assertTrue(cookie.contains("Max-Age=2592000"));
        JsonNode body=json.readTree(result.body());
        assertEquals("Người kiểm thử",body.at("/data/user/displayName").asText());
        assertFalse(result.body().contains("password_hash")); assertFalse(result.body().contains("authVersion"));
    }
    @Test void realHttpCookieSessionsAreIndependentAndVersionRevocationHitsDatabase() throws Exception {
        var first=browser(); var second=browser(); login(first); login(second);
        assertEquals(200,send(first,"GET","/auth/me",null,null).statusCode());
        assertEquals(200,send(first,"POST","/auth/logout",csrf(first),null).statusCode());
        assertEquals(401,send(first,"GET","/auth/me",null,null).statusCode());
        assertEquals(200,send(second,"GET","/auth/me",null,null).statusCode());
        jdbc.update("UPDATE users SET status='LOCKED',auth_version=auth_version+1 WHERE id=?",userId);
        assertEquals(401,send(second,"GET","/auth/me",null,null).statusCode());
        jdbc.update("UPDATE users SET status='ACTIVE' WHERE id=?",userId);
        assertEquals(401,send(second,"GET","/auth/me",null,null).statusCode());
    }
    @Test void csrfAndUnknownJsonFieldsUseUnifiedErrorEnvelope() throws Exception {
        var browser=browser();
        var missingCsrf=send(browser,"POST","/auth/login",null,Map.of("username","Tester","password","password123"));
        assertEquals(403,missingCsrf.statusCode());
        assertEquals("CSRF_INVALID",json.readTree(missingCsrf.body()).path("code").asText());
        var invalid=send(browser,"POST","/auth/login",csrf(browser),Map.of("username","Tester","password","password123","pin","sensitive"));
        assertEquals(400,invalid.statusCode()); assertFalse(invalid.body().contains("sensitive"));
        assertEquals("no-store",invalid.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals("Accept-Language",invalid.headers().firstValue("Vary").orElseThrow());
    }
    @Test void catalogAndTesterCommandsCheckAdminAndKeepUsernameImmutable() throws Exception {
        UUID admin=UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,'admin','Admin',?,'ADMIN')",admin,passwords.encode("password123"));
        var browser=browser();
        assertEquals(200,send(browser,"POST","/auth/login",csrf(browser),Map.of("username","admin","password","password123")).statusCode());
        var created=send(browser,"POST","/merchants",csrf(browser),Map.of("mid","123456789012345","name","Shop","mcc","5411","location","Hanoi"));
        assertEquals(201,created.statusCode());
        String merchant=json.readTree(created.body()).at("/data/id").asText();
        var terminal=send(browser,"POST","/terminals",csrf(browser),Map.of("terminalType","POS","name","POS","tid","12345678","merchantId",merchant,"location","Hanoi"));
        assertEquals(201,terminal.statusCode());
        String terminalId=json.readTree(terminal.body()).at("/data/id").asText();
        assertEquals(409,send(browser,"PATCH","/terminals/"+terminalId,csrf(browser),Map.of("terminalType","ATM")).statusCode());
        var tester=browser();login(tester);
        assertEquals(403,send(tester,"POST","/merchants",csrf(tester),Map.of("mid","987654321012345","name","Shop","mcc","5411","location","Hanoi")).statusCode());
        assertEquals(403,send(tester,"GET","/users",null,null).statusCode());
        var user=send(browser,"POST","/users",csrf(browser),Map.of("username","NewTester","displayName","New Tester","password","password123"));
        assertEquals(201,user.statusCode());
        String id=json.readTree(user.body()).at("/data/id").asText();
        assertEquals(400,send(browser,"PATCH","/users/"+id,csrf(browser),Map.of("username","Renamed","displayName","Other")).statusCode());
        var card=send(browser,"POST","/test-cards",csrf(browser),Map.of("name","Shared","pan",CardDatabaseTest.PAN,"expiryYymm",CardDatabaseTest.EXPIRY,"track2",CardDatabaseTest.TRACK));
        assertEquals(201,card.statusCode());assertFalse(card.body().contains(CardDatabaseTest.PAN));
        String cardId=json.readTree(card.body()).at("/data/id").asText();
        var list=send(tester,"GET","/test-cards",null,null);assertEquals(200,list.statusCode());assertFalse(list.body().contains(CardDatabaseTest.PAN));
        assertEquals(403,send(tester,"POST","/test-cards/"+cardId+"/reveal",csrf(tester),null).statusCode());
        var reveal=send(browser,"POST","/test-cards/"+cardId+"/reveal",csrf(browser),null);
        assertEquals(200,reveal.statusCode());assertEquals(CardDatabaseTest.PAN,json.readTree(reveal.body()).at("/data/pan").asText());
        assertEquals("no-store",reveal.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals(200,send(browser,"POST","/users/"+userId+"/lock",csrf(browser),null).statusCode());
        assertEquals(401,send(tester,"GET","/auth/me",null,null).statusCode());
    }
    @Test void defaultReadinessNeverAcceptsOrStartsNetworkWork() throws Exception {
        assertFalse(connectionReadiness.ready());var browser=browser();login(browser);
        var body=Map.of("transactionType","RETAIL","terminalId",UUID.randomUUID().toString(),"testCardId",UUID.randomUUID().toString(),"amountMinor","10000");
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1/transactions"))
            .timeout(java.time.Duration.ofSeconds(15)).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf(browser))
            .header("Idempotency-Key",UUID.randomUUID().toString()).POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var result=browser.send(request,HttpResponse.BodyHandlers.ofString());assertEquals(503,result.statusCode());
        assertEquals("ACQ_NOT_READY",json.readTree(result.body()).path("code").asText());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM transactions",Integer.class));
    }
}
