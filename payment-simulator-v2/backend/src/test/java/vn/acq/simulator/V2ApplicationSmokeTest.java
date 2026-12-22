package vn.acq.simulator;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"acq.napas.host=","acq.management.enabled=false","acq.demo.enabled=true","acq.demo.admin-username=SmokeAdmin","acq.demo.admin-password=SmokeAdmin!1","acq.demo.tester-username=SmokeTester","acq.demo.tester-password=SmokeTester!1"})
@Testcontainers
class V2ApplicationSmokeTest {
 @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_smoke_test_v2");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry p){p.add("spring.datasource.url",()->DB.getJdbcUrl().split("\\?",2)[0]);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);p.add("acq.database-name",DB::getDatabaseName);p.add("acq.card-key",CardPayloadCipherTest::key);}
 @LocalServerPort int port;@Autowired JdbcTemplate jdbc;@Autowired org.springframework.context.ApplicationContext context;
 @Test void isolatedRuntimeHasOnlyV2SchemaAndSideEffectFreeHealth()throws Exception{
   assertEquals(14,jdbc.queryForObject("select count(*) from information_schema.tables where table_schema='public' and table_type='BASE TABLE'",Integer.class));
   assertEquals(0,jdbc.queryForObject("select count(*) from transactions",Integer.class));
   assertEquals(1,context.getBeansOfType(org.springframework.security.web.SecurityFilterChain.class).size());
   var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/healthz")).GET().build(),HttpResponse.BodyHandlers.ofString());
   assertEquals(200,response.statusCode());assertFalse(response.headers().firstValue("Set-Cookie").isPresent());assertTrue(response.body().contains("UP"));
 }
}
