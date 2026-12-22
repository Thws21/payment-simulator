package vn.acq.simulator;

import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"acq.worker.enabled=true","acq.napas.auto-connect-on-startup=false","acq.napas.host=","acq.management.enabled=false","acq.ws.allowed-origins=http://localhost:5173"})
@Testcontainers
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class WebSocketRuntimeTest {
    static final ServerSocket PEER;
    static {try {PEER=new ServerSocket(0,10,InetAddress.getByName("127.0.0.1"));PEER.setSoTimeout(5000);}catch(Exception error){throw new IllegalStateException(error);}}
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_ws_test_v2");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",()->POSTGRES.getJdbcUrl().split("\\?",2)[0]);p.add("spring.datasource.username",POSTGRES::getUsername);p.add("spring.datasource.password",POSTGRES::getPassword);
        p.add("acq.database-name",POSTGRES::getDatabaseName);p.add("acq.card-key",CardPayloadCipherTest::key);
        p.add("acq.napas.host",()->"127.0.0.1");p.add("acq.napas.port",PEER::getLocalPort);p.add("acq.iso.acquirer-id",()->"999999");
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired vn.acq.simulator.notification.AuthorizedSessionRegistry registry;
    @Autowired vn.acq.simulator.integration.napas.NapasConnectionManager napas;
    @Autowired vn.acq.simulator.transaction.worker.TransactionWorker worker;
    @Autowired vn.acq.simulator.transaction.service.TransactionSubmissionService transactions;
    @Autowired vn.acq.simulator.merchant.service.MerchantService merchants;
    @Autowired vn.acq.simulator.terminal.service.TerminalService terminals;
    @Autowired vn.acq.simulator.card.service.TestCardService cards;
    @AfterAll static void closePeer(@Autowired vn.acq.simulator.transaction.worker.WorkerRuntime runtime,@Autowired vn.acq.simulator.notification.AuthorizedSessionRegistry sessions) throws Exception {runtime.stop();sessions.close();PEER.close();}
    HttpClient browser() {return HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).connectTimeout(java.time.Duration.ofSeconds(5)).build();}
    HttpResponse<String> http(HttpClient browser,String method,String path,String csrf,String body) throws Exception {
        var r=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/v1"+path)).timeout(java.time.Duration.ofSeconds(10));
        if(csrf!=null)r.header("X-CSRF-TOKEN",csrf);if(body!=null)r.header("Content-Type","application/json");
        return browser.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    String csrf(HttpClient browser) throws Exception {return json.readTree(http(browser,"GET","/auth/csrf",null,null).body()).at("/data/token").asText();}
    void login(HttpClient browser) throws Exception {assertEquals(200,http(browser,"POST","/auth/login",csrf(browser),"{\"username\":\"wsTester\",\"password\":\"password123\"}").statusCode());}
    static class Listener implements WebSocket.Listener {
        final CompletableFuture<Integer> closed=new CompletableFuture<>();final BlockingQueue<String> text=new LinkedBlockingQueue<>();final StringBuilder pending=new StringBuilder();
        @Override public void onOpen(WebSocket ws) {ws.request(1);}
        @Override public CompletionStage<?> onText(WebSocket ws,CharSequence value,boolean last) {pending.append(value);if(last){text.add(pending.toString());pending.setLength(0);}ws.request(1);return null;}
        @Override public CompletionStage<?> onClose(WebSocket ws,int code,String reason) {closed.complete(code);return null;}
        @Override public void onError(WebSocket ws,Throwable error) {closed.completeExceptionally(error);}
    }
    CompletableFuture<WebSocket> connect(HttpClient browser,String origin,Listener listener) {
        var builder=browser.newWebSocketBuilder().connectTimeout(java.time.Duration.ofSeconds(5));if(origin!=null)builder.header("Origin",origin);
        return builder.buildAsync(URI.create("ws://localhost:"+port+"/ws"),listener);
    }
    int rejected(HttpClient browser,String origin) throws Exception {
        var error=assertThrows(ExecutionException.class,()->connect(browser,origin,new Listener()).get(5,TimeUnit.SECONDS));
        return assertInstanceOf(WebSocketHandshakeException.class,error.getCause()).getResponse().statusCode();
    }
    @Test void handshakeRequiresCookieAndExactOriginAndLogoutClosesOnlyOwnSocket() throws Exception {
        jdbc.execute("TRUNCATE users CASCADE");UUID id=UUID.randomUUID();jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,'wsTester','Tester',?,'TESTER')",id,passwords.encode("password123"));
        var first=browser();var second=browser();login(first);login(second);
        assertEquals(401,rejected(browser(),"http://localhost:5173"));
        assertEquals(403,rejected(first,"https://untrusted.invalid"));
        assertEquals(403,rejected(first,null));
        var a=new Listener();var b=new Listener();var one=connect(first,"http://localhost:5173",a).get(5,TimeUnit.SECONDS);var two=connect(second,"http://localhost:5173",b).get(5,TimeUnit.SECONDS);
        try {
            assertEquals(200,http(first,"POST","/auth/logout",csrf(first),null).statusCode());assertEquals(1008,a.closed.get(5,TimeUnit.SECONDS));assertFalse(b.closed.isDone());
            jdbc.update("UPDATE users SET auth_version=auth_version+1 WHERE id=?",id);registry.sweep();assertEquals(1008,b.closed.get(5,TimeUnit.SECONDS));
        } finally {one.abort();two.abort();}
    }
    @Test void committedTransactionRunsThroughRealLocalTcpAndPushesResultWithoutReplay() throws Exception {
        jdbc.execute("TRUNCATE users,merchants CASCADE");UUID user=UUID.randomUUID(),adminId=UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,'wsTester','Tester',?,'TESTER')",user,passwords.encode("password123"));
        jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,'wsAdmin','Admin','unused','ADMIN')",adminId);
        var admin=new vn.acq.simulator.common.security.Actor(adminId,"ADMIN");var actor=new vn.acq.simulator.common.security.Actor(user,"TESTER");
        UUID merchant=merchants.create(admin,new vn.acq.simulator.merchant.dto.MerchantRequest("123456789012345","Shop","5411","Hanoi",null)).id();
        UUID terminal=terminals.create(admin,new vn.acq.simulator.terminal.dto.CreateTerminalRequest("POS","POS","12345678",merchant,null,null,null,"Hanoi")).id();
        UUID card=cards.create(admin,new vn.acq.simulator.card.dto.TestCardRequest("Synthetic",CardDatabaseTest.PAN,CardDatabaseTest.EXPIRY,CardDatabaseTest.TRACK,null)).id();
        cards.assign(admin,card,actor.id());
        var browser=browser();login(browser);var listener=new Listener();var ws=connect(browser,"http://localhost:5173",listener).get(5,TimeUnit.SECONDS);
        var sends=new java.util.concurrent.atomic.AtomicInteger();
        var peer=CompletableFuture.runAsync(()-> {
            try(var socket=PEER.accept()) {
                socket.setSoTimeout(5000);var codec=new vn.acq.simulator.integration.iso8583.codec.NapasCodec();
                var signon=codec.decodeBody(vn.acq.simulator.integration.iso8583.codec.IsoFraming.readBody(socket.getInputStream()));var f=new TreeMap<Integer,String>();
                for(int n:new int[]{7,11,32,70})f.put(n,signon.text(n));f.put(39,"00");socket.getOutputStream().write(codec.encodeFrame(vn.acq.simulator.integration.iso8583.codec.IsoMessage.text("0810",f,true)));
                var request=codec.decodeBody(vn.acq.simulator.integration.iso8583.codec.IsoFraming.readBody(socket.getInputStream()));assertEquals("0200",request.mti());sends.incrementAndGet();f.clear();
                for(int n:new int[]{2,3,4,7,11,32,37,41,49})f.put(n,request.text(n));f.put(39,"00");socket.getOutputStream().write(codec.encodeFrame(vn.acq.simulator.integration.iso8583.codec.IsoMessage.text("0210",f,false)));socket.getOutputStream().flush();
            } catch(Exception error) {throw new CompletionException(error);}
        });
        try {
            napas.connect(vn.acq.simulator.integration.napas.dto.ControlActor.serverScript());NapasTestPeer.await(napas::ready);
            String key=UUID.randomUUID().toString();var input=new vn.acq.simulator.transaction.dto.CreateTransactionRequest("RETAIL",terminal,card,"123");UUID id=transactions.create(actor,key,input).data().transactionId();
            peer.get(5,TimeUnit.SECONDS);boolean approved=false;long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            while(System.nanoTime()<until) {String value=listener.text.poll(200,TimeUnit.MILLISECONDS);if(value!=null) {var event=json.readTree(value);if(event.at("/data/transactionId").asText().equals(id.toString()) && event.at("/data/deliveryStatus").asText().equals("RESPONSE_RECEIVED")) {assertEquals("APPROVED",event.at("/data/businessOutcome").asText());approved=true;break;}}}
            assertTrue(approved);assertEquals(id,transactions.create(actor,key,input).data().transactionId());worker.processNext();assertEquals(1,sends.get());
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM send_attempts",Integer.class));
        } finally {ws.abort();napas.disconnect(vn.acq.simulator.integration.napas.dto.ControlActor.serverScript());}
    }
}
