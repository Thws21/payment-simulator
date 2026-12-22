package vn.acq.simulator;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import vn.acq.simulator.user.service.DemoBootstrapService;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"acq.worker.enabled=false","acq.napas.auto-connect-on-startup=false","acq.napas.host=","acq.management.enabled=false","acq.demo.enabled=false"})
@Testcontainers
class DemoBootstrapTest {
 @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_seed_test_v2");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry p){p.add("spring.datasource.url",()->DB.getJdbcUrl().split("\\?",2)[0]);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);p.add("acq.database-name",DB::getDatabaseName);p.add("acq.card-key",CardPayloadCipherTest::key);}
 @Autowired DemoBootstrapService seed;@Autowired JdbcTemplate jdbc;@Autowired PasswordEncoder passwords;
 @org.junit.jupiter.api.BeforeEach void clean(){jdbc.execute("TRUNCATE users, merchants, terminals, test_cards CASCADE");}
 @Test void seedCreatesOwnedTesterWithoutHistoryAndDoesNotResetEditsOnRerun(){
   var settings=new DemoBootstrapService.Accounts("Admin","InitialAdmin!1","Tester","InitialTester!1");
   seed.initialize(settings,null);
   assertEquals(2,jdbc.queryForObject("select count(*) from users",Integer.class));
   assertTrue(passwords.matches("InitialAdmin!1",jdbc.queryForObject("select password_hash from users where username='Admin'",String.class)));
   assertEquals(1,jdbc.queryForObject("select count(*) from users t join users a on t.created_by=a.id where t.role='TESTER' and a.role='ADMIN'",Integer.class));
   jdbc.update("update users set display_name='Edited',status='LOCKED',auth_version=8 where username='Tester'");
   seed.initialize(new DemoBootstrapService.Accounts("Admin","ChangedAdmin!1","Tester","ChangedTester!1"),null);
   assertEquals("Edited",jdbc.queryForObject("select display_name from users where username='Tester'",String.class));
   assertEquals(8,jdbc.queryForObject("select auth_version from users where username='Tester'",Integer.class));
   assertEquals(0,jdbc.queryForObject("select count(*) from transactions",Integer.class));
   assertFalse(settings.toString().contains("InitialAdmin"));
 }
 @Test void invalidPasswordFailsBeforeWritingAnAccount(){
   assertThrows(RuntimeException.class,()->seed.initialize(new DemoBootstrapService.Accounts("BadAdmin","password with spaces","BadTester","Password!1"),null));
   assertEquals(0,jdbc.queryForObject("select count(*) from users where username='BadAdmin'",Integer.class));
 }
 @Test void catalogIsEncryptedAndImportedOnlyOnceWithoutOverwritingEditedData(){
   var accounts=new DemoBootstrapService.Accounts("Admin","InitialAdmin!1","Tester","InitialTester!1");
   var merchant=new vn.acq.simulator.merchant.dto.MerchantRequest("MERCHANT0000001","Shop","5411","Hanoi",null);
   var pos=new DemoBootstrapService.SeedTerminal("POS","POS","POS00001",merchant.mid(),null,null,null,"Hanoi");
   var atm=new DemoBootstrapService.SeedTerminal("ATM","ATM","ATM00001",null,"Bank","ACCEPTOR0000001","6011","Hanoi");
   var card=new vn.acq.simulator.card.dto.TestCardRequest("Shared","9999990000000014","2912","9999990000000014=2912101000000",null);
   var catalog=new DemoBootstrapService.Catalog(List.of(merchant),List.of(pos,atm),List.of(card));seed.initialize(accounts,catalog);
   assertEquals(2,jdbc.queryForObject("select count(*) from terminals",Integer.class));
   assertFalse(new String(jdbc.queryForObject("select protected_payload from test_cards",byte[].class),java.nio.charset.StandardCharsets.ISO_8859_1).contains("9999990000000014"));
   jdbc.update("update test_cards set name='Edited card',active=false");jdbc.update("update merchants set name='Edited shop'");
   seed.initialize(accounts,catalog);
   assertEquals(1,jdbc.queryForObject("select count(*) from test_cards",Integer.class));assertEquals("Edited card",jdbc.queryForObject("select name from test_cards",String.class));
   assertEquals("Edited shop",jdbc.queryForObject("select name from merchants",String.class));assertEquals(0,jdbc.queryForObject("select count(*) from transactions",Integer.class));
 }
 @Test void invalidCatalogRollsBackAccountsAndAllImportedRows(){
   var catalog=new DemoBootstrapService.Catalog(List.of(new vn.acq.simulator.merchant.dto.MerchantRequest("MERCHANT0000001","Shop","5411","Hanoi",null)),List.of(),List.of(new vn.acq.simulator.card.dto.TestCardRequest("Invalid","123","2912","123=2912101",null)));
   assertThrows(RuntimeException.class,()->seed.initialize(new DemoBootstrapService.Accounts("Admin","InitialAdmin!1","Tester","InitialTester!1"),catalog));
   assertEquals(0,jdbc.queryForObject("select count(*) from users",Integer.class));assertEquals(0,jdbc.queryForObject("select count(*) from merchants",Integer.class));
 }
}
