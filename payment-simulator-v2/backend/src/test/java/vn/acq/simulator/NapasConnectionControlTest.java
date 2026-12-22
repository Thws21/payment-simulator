package vn.acq.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import vn.acq.simulator.integration.napas.NapasConnectionManager;
import vn.acq.simulator.integration.napas.control.ManagementControlServer;
import vn.acq.simulator.integration.iso8583.codec.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"acq.demo.admin-username=admin","acq.worker.enabled=false","acq.napas.auto-connect-on-startup=false","acq.napas.host=","acq.management.enabled=false","acq.management.bind-address=127.0.0.1","acq.management.allow-container-bind=false"})
@Testcontainers
class NapasConnectionControlTest {
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_napas_control_v2");
    static final String SECRET="synthetic-management-key-for-tests-only",KEY=CardPayloadCipherTest.key();
    static final ServerSocket PEER;
    static { try { PEER=new ServerSocket(0,10,InetAddress.getLoopbackAddress());PEER.setSoTimeout(2000); } catch(Exception e) { throw new IllegalStateException(e); } }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().split("\\?",2)[0]);p.add("spring.datasource.username",POSTGRES::getUsername);p.add("spring.datasource.password",POSTGRES::getPassword);
        p.add("acq.database-name",POSTGRES::getDatabaseName);p.add("acq.card-key", () -> KEY);p.add("acq.iso.acquirer-id", () -> "999999");
        p.add("acq.napas.host", () -> "127.0.0.1");p.add("acq.napas.port",PEER::getLocalPort);
        p.add("acq.management.enabled", () -> true);p.add("acq.management.port", () -> 0);p.add("acq.management.secret", () -> SECRET);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired NapasConnectionManager manager;
    @Autowired ManagementControlServer internal;
    @Autowired vn.acq.simulator.auth.service.AdminPasswordService adminPasswords;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired vn.acq.simulator.transaction.service.TransactionSubmissionService transactions;
    @Autowired vn.acq.simulator.transaction.service.TransactionLifecycleService lifecycle;
    @Autowired vn.acq.simulator.transaction.service.TransactionQueryService queries;
    @Autowired vn.acq.simulator.merchant.service.MerchantService merchants;
    @Autowired vn.acq.simulator.terminal.service.TerminalService terminals;
    @Autowired vn.acq.simulator.card.service.TestCardService cards;
    HttpClient admin,tester;
    @BeforeEach void seed() throws Exception {
        jdbc.execute("TRUNCATE users CASCADE");
        for(String name:List.of("admin","tester")) jdbc.update("INSERT INTO users(username,display_name,password_hash,role) VALUES (?,?,?,?)",name,name,passwords.encode("password123"),"admin".equals(name)?"ADMIN":"TESTER");
        admin=login("admin");tester=login("tester");
    }
    @AfterAll static void closePeer() throws Exception { PEER.close(); }
    HttpClient login(String username) throws Exception {
        var client=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        assertEquals(200,web(client,"POST","/auth/login",Map.of("username",username,"password","password123"),true).statusCode());return client;
    }
    HttpResponse<String> web(HttpClient client,String method,String path,Object body,boolean csrf) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(5));
        if(csrf) { String token=json.readTree(web(client,"GET","/auth/csrf",null,false).body()).at("/data/token").asText();request.header("X-CSRF-TOKEN",token); }
        if(body!=null) request.header("Content-Type","application/json");
        return client.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> script(String method,String suffix,String secret,String browserHeader) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+internal.port()+"/internal/v1/napas-connection"+suffix)).timeout(Duration.ofSeconds(5));
        if(secret!=null) request.header("X-ACQ-Management-Key",secret);if(browserHeader!=null) request.header("Origin",browserHeader);
        return HttpClient.newHttpClient().send(request.method(method,HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void adminPasswordChangeRequiresCsrfCurrentPasswordAndAdminAndRevokesOtherBrowsers() throws Exception {
        var other=login("admin");var input=Map.of("currentPassword","password123","newPassword","Changed!2");
        assertEquals(403,web(admin,"POST","/auth/password",input,false).statusCode());
        assertEquals(403,web(tester,"POST","/auth/password",input,true).statusCode());
        assertEquals(422,web(admin,"POST","/auth/password",Map.of("currentPassword","incorrect123","newPassword","Changed!2"),true).statusCode());
        assertEquals(200,web(admin,"POST","/auth/password",input,true).statusCode());
        assertEquals(401,web(other,"GET","/auth/me",null,false).statusCode());
        assertEquals(200,web(tester,"GET","/auth/me",null,false).statusCode());
        var fresh=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        assertEquals(401,web(fresh,"POST","/auth/login",Map.of("username","admin","password","password123"),true).statusCode());
        assertEquals(200,web(fresh,"POST","/auth/login",Map.of("username","admin","password","Changed!2"),true).statusCode());
    }
    @Test void recoveryIsManagementOnlyAuthenticatedAndRejectsBrowserHeaders() throws Exception {
        String path="/internal/v1/admin-password/recover";
        for(String key:List.of("wrong",SECRET)) {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+internal.port()+path)).header("X-ACQ-Management-Key",key)
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString("{\"password\":\"Recovered!3\"}"));
            assertEquals(key.equals(SECRET)?200:401,HttpClient.newHttpClient().send(request.build(),HttpResponse.BodyHandlers.ofString()).statusCode());
        }
        assertEquals(401,web(admin,"GET","/auth/me",null,false).statusCode());
        assertEquals(200,web(tester,"GET","/auth/me",null,false).statusCode());
        var browser=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+internal.port()+path)).header("X-ACQ-Management-Key",SECRET)
            .header("Origin","http://localhost").POST(HttpRequest.BodyPublishers.ofString("{\"password\":\"Another!4\"}"));
        assertEquals(403,HttpClient.newHttpClient().send(browser.build(),HttpResponse.BodyHandlers.ofString()).statusCode());
        assertFalse(jdbc.queryForObject("SELECT details::text FROM events WHERE event_type='ADMIN_PASSWORD_RECOVERED'",String.class).contains("Recovered!3"));
        var fresh=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        assertEquals(200,web(fresh,"POST","/auth/login",Map.of("username","admin","password","Recovered!3"),true).statusCode());
        assertEquals(404,web(fresh,"POST",path,Map.of("password","Another!4"),true).statusCode());
    }
    @Test void recoveryReadsLatestVersionAfterWaitingForConcurrentPasswordUpdate() throws Exception {
        var locked=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        try(var workers=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=workers.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status->{
                jdbc.queryForObject("SELECT auth_version FROM users WHERE username='admin' FOR UPDATE",Long.class);
                jdbc.update("UPDATE users SET auth_version=auth_version+1 WHERE username='admin'");locked.countDown();
                try { if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Lock timeout"); }
                catch(InterruptedException e) { throw new IllegalStateException(e); }return null;
            }));
            assertTrue(locked.await(5,java.util.concurrent.TimeUnit.SECONDS));
            var second=workers.submit(()->adminPasswords.recover("Concurrent!4"));
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);boolean waiting=false;
            while(System.nanoTime()<deadline) {
                waiting=jdbc.queryForObject("SELECT count(*)>0 FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query ILIKE '%users%'",Boolean.class);
                if(waiting) break;Thread.sleep(20);
            }
            assertTrue(waiting,"Recovery must wait for row lock");release.countDown();first.get(5,java.util.concurrent.TimeUnit.SECONDS);second.get(5,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(3L,jdbc.queryForObject("SELECT auth_version FROM users WHERE username='admin'",Long.class));
        } finally { release.countDown(); }
    }
    @Test void webAndScriptShareOneSocketAndControlAuditDoesNotContainSecret() throws Exception {
        assertEquals(403,web(tester,"GET","/system/napas-connection",null,false).statusCode());
        assertEquals(403,web(tester,"POST","/system/napas-connection/connect",null,true).statusCode());
        assertEquals(403,web(admin,"POST","/system/napas-connection/connect",null,false).statusCode());
        assertEquals(400,web(admin,"POST","/system/napas-connection/connect",Map.of("host","forbidden"),true).statusCode());
        assertEquals(202,web(admin,"POST","/system/napas-connection/connect",null,true).statusCode());
        try(Socket socket=PEER.accept()) {
            socket.setSoTimeout(2000);var codec=new NapasCodec();var signon=codec.decodeBody(IsoFraming.readBody(socket.getInputStream()));
            assertEquals(200,script("POST","/connect",SECRET,null).statusCode());
            var fields=new TreeMap<Integer,String>();for(int n:List.of(7,11,32,70)) fields.put(n,signon.text(n));fields.put(39,"00");
            socket.getOutputStream().write(codec.encodeFrame(IsoMessage.text("0810",fields,true)));NapasTestPeer.await(manager::ready);
            var status=web(admin,"GET","/system/napas-connection",null,false);assertEquals(200,status.statusCode());
            assertTrue(json.readTree(status.body()).at("/data/ready").asBoolean());assertTrue(json.readTree(status.body()).at("/data/connectionSequence").isTextual());assertFalse(status.body().contains(SECRET));
            assertEquals(202,script("POST","/disconnect",SECRET,null).statusCode());NapasTestPeer.await(() -> "DISCONNECTED".equals(manager.snapshot().status()));
            assertEquals(200,web(admin,"POST","/system/napas-connection/disconnect",null,true).statusCode());
        }
        String audit=jdbc.queryForObject("SELECT jsonb_agg(details)::text FROM events WHERE event_type='NAPAS_CONNECTION_CONTROL'",String.class);
        assertNotNull(audit);assertTrue(audit.contains("SERVER_SCRIPT"));assertTrue(audit.contains("WEB"));assertFalse(audit.contains(SECRET));
    }
    @Test void internalPortRejectsMissingWrongKeyAndBrowserOrigin() throws Exception {
        assertEquals(401,script("GET","",null,null).statusCode());assertEquals(401,script("GET","","wrong",null).statusCode());
        assertEquals(403,script("GET","",SECRET,"http://localhost:"+port).statusCode());
        assertEquals(200,script("GET","",SECRET,null).statusCode());assertEquals(405,script("POST","",SECRET,null).statusCode());
    }
    @Test void disconnectPreservesWrittenEvidenceAndMarksPendingUnknownWithoutReplay() throws Exception {
        assertEquals(202,web(admin,"POST","/system/napas-connection/connect",null,true).statusCode());
        try(Socket socket=PEER.accept()) {
            socket.setSoTimeout(2000);var codec=new NapasCodec();var request=codec.decodeBody(IsoFraming.readBody(socket.getInputStream()));
            var fields=new TreeMap<Integer,String>();for(int n:List.of(7,11,32,70)) fields.put(n,request.text(n));fields.put(39,"00");
            socket.getOutputStream().write(codec.encodeFrame(IsoMessage.text("0810",fields,true)));NapasTestPeer.await(manager::ready);
            var owner=new vn.acq.simulator.common.security.Actor(jdbc.queryForObject("SELECT id FROM users WHERE username='tester'",UUID.class),"TESTER");
            var root=new vn.acq.simulator.common.security.Actor(jdbc.queryForObject("SELECT id FROM users WHERE username='admin'",UUID.class),"ADMIN");
            UUID merchant=merchants.create(root,new vn.acq.simulator.merchant.dto.MerchantRequest("123456789012345","Shop","5411","Hanoi",null)).id();
            UUID terminal=terminals.create(root,new vn.acq.simulator.terminal.dto.CreateTerminalRequest("POS","POS","12345678",merchant,null,null,null,"Hanoi")).id();
            UUID card=cards.create(root,new vn.acq.simulator.card.dto.TestCardRequest("Shared",CardDatabaseTest.PAN,CardDatabaseTest.EXPIRY,CardDatabaseTest.TRACK,null)).id();
            cards.assign(root,card,owner.id());
            UUID id=transactions.create(owner,UUID.randomUUID().toString(),new vn.acq.simulator.transaction.dto.CreateTransactionRequest("RETAIL",terminal,card,"10000")).data().transactionId();
            UUID token=lifecycle.claim(id).orElseThrow().dispatchToken();
            // Payload chỉ là fixture transport tối thiểu, không phải vector nghiệp vụ/Issuer.
            var body=new vn.acq.simulator.transaction.port.PreparedMessage("02000000000000000000".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            var evidence=manager.send(body,new vn.acq.simulator.transaction.port.SendCallbacks() {
                public void beforeWrite() { assertTrue(lifecycle.beginSend(id,token,Map.of(),java.time.Instant.now())); }
                public void afterWrite() { lifecycle.written(id,token,java.time.Instant.now()); }
            });
            assertEquals(vn.acq.simulator.transaction.port.TransactionTransport.WriteState.WRITTEN,evidence.state());IsoFraming.readBody(socket.getInputStream());
            assertEquals(202,script("POST","/disconnect",SECRET,null).statusCode());
            NapasTestPeer.await(() -> "SENT_UNKNOWN".equals(queries.detail(owner,id,Locale.ENGLISH).deliveryStatus()));
            var detail=queries.detail(owner,id,Locale.ENGLISH);assertEquals("UNKNOWN",detail.businessOutcome());assertEquals("REQUIRED",detail.reviewStatus());
            assertEquals("WRITE_COMPLETED",detail.sendAttempts().getFirst().result());assertEquals(1,detail.messages().size());assertTrue(lifecycle.claim(id).isEmpty());
        }
    }
}
