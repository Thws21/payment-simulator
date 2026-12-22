package vn.acq.simulator;

import java.util.UUID;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.config.DatabaseSafetyGuard;
import vn.acq.simulator.journal.service.AuditJournal;
import vn.acq.simulator.user.service.UserAccessService;
import vn.acq.simulator.merchant.service.MerchantService;
import vn.acq.simulator.merchant.dto.MerchantRequest;
import vn.acq.simulator.terminal.service.TerminalService;
import vn.acq.simulator.terminal.dto.*;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation=Propagation.NOT_SUPPORTED)
@Testcontainers
@Import({MerchantService.class,TerminalService.class,AuditJournal.class,UserAccessService.class,DatabaseSafetyGuard.class,CatalogAccessTest.Time.class})
class CatalogAccessTest {
    @Test void storesShortMidAndRejectsSameWireMidDespiteDifferentPadding() {
        var created=merchants.create(admin,new MerchantRequest("48434","Short MID","4000","Hanoi",null));
        assertEquals("48434",created.mid());
        assertEquals("48434",jdbc.queryForObject("SELECT mid FROM merchants WHERE id=?",String.class,created.id()));
        assertEquals("MID_ALREADY_EXISTS",assertThrows(ApiException.class,()->merchants.create(admin,new MerchantRequest("48434          ","Duplicate wire MID","4000","Hanoi",null))).code());
    }
    @Test void midValidationAllowsOneToFifteenAsciiCharactersOnly() {
        for(String value:java.util.List.of("4","48434","MERCHANT0000001")) assertEquals(value,new MerchantRequest(value,"Shop","5411","Hanoi",null).mid());
        for(String value:java.util.List.of("","1234567890123456","Việt")) assertThrows(ApiException.class,()->new MerchantRequest(value,"Shop","5411","Hanoi",null));
    }
    @TestConfiguration static class Time { @Bean Clock clock() { return Clock.systemUTC(); } }
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_catalog_test_v2");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().split("\\?",2)[0]);
        p.add("spring.datasource.username",POSTGRES::getUsername);p.add("spring.datasource.password",POSTGRES::getPassword);p.add("acq.database-name",POSTGRES::getDatabaseName);
    }
    @Autowired MerchantService merchants;
    @Autowired TerminalService terminals;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    Actor admin,tester,other;
    UUID merchant;
    @BeforeEach void seed() {
        jdbc.execute("TRUNCATE users,merchants CASCADE");
        admin=actor("admin","ADMIN");tester=actor("tester","TESTER");other=actor("other","TESTER");
        merchant=merchants.create(admin,new MerchantRequest("123456789012345","Merchant","5411","Hanoi",null)).id();
    }
    Actor actor(String name,String role) {
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,?,?,'placeholder',?)",id,name,name,role);return new Actor(id,role);
    }
    UUID pos(String tid) { return terminals.create(admin,new CreateTerminalRequest("POS","POS",tid,merchant,null,null,null,"Hanoi")).id(); }
    @Test void merchantDeactivationBlocksPosCatalogAndNewTransactions() {
        UUID pos=pos("12345678");
        assertTrue(terminals.get(tester,pos).availableForNewTransactions());
        merchants.update(admin,merchant,new MerchantRequest(null,null,null,null,false));
        assertFalse(terminals.get(admin,pos).availableForNewTransactions());
        assertEquals(0,terminals.list(tester,new TerminalFilter(null,null,null,null,null,"CATALOG",0,20)).totalElements());
        assertEquals("TERMINAL_UNAVAILABLE",assertThrows(ApiException.class, () -> terminals.requireForTransaction(pos,"RETAIL")).code());
        assertEquals("DEACTIVATED",merchants.delete(admin,merchant).deletionMode());
    }
    @Test void typeRulesTidUniquenessAndCapabilitiesAreEnforcedOnServer() {
        UUID pos=pos("12345678");
        assertEquals("TID_ALREADY_EXISTS",assertThrows(ApiException.class, () -> terminals.create(admin,new CreateTerminalRequest("ATM","ATM","12345678",null,"Operator","123456789012345","6011","Hanoi"))).code());
        assertThrows(ApiException.class, () -> terminals.create(admin,new CreateTerminalRequest("POS","POS","87654321",merchant,"invalid",null,null,"Hanoi")));
        assertEquals("TERMINAL_TYPE_IMMUTABLE",assertThrows(ApiException.class, () -> terminals.update(admin,pos,new UpdateTerminalRequest("ATM",null,null,null,null,null,null,null,null))).code());
        assertEquals("TRANSACTION_TYPE_NOT_SUPPORTED",assertThrows(ApiException.class, () -> terminals.requireForTransaction(pos,"CASH")).code());
        assertEquals("ACCESS_DENIED",assertThrows(ApiException.class, () -> merchants.create(tester,new MerchantRequest("987654321012345","Bad","5411","Hanoi",null))).code());
        UUID atm=terminals.create(admin,new CreateTerminalRequest("ATM","ATM","87654321",null,"Operator","123456789012345","6011","Hanoi")).id();
        assertEquals("6011",terminals.requireForTransaction(atm,"CASH").mcc());
        assertEquals("123456789012345",terminals.requireForTransaction(pos,"RETAIL").merchant().mid());
    }
    @Test void historyIncludesOnlyOwnedHistoricalDevicesIncludingInactive() {
        UUID own=pos("12345678"), others=pos("87654321"), unused=pos("11223344");
        history(tester.id(),own);history(other.id(),others);
        terminals.update(admin,own,new UpdateTerminalRequest(null,null,null,null,null,null,null,null,false));
        var result=terminals.list(tester,new TerminalFilter(null,null,null,null,null,"HISTORY",0,20));
        assertEquals(1,result.totalElements());assertEquals(own,result.items().getFirst().id());assertFalse(result.items().getFirst().active());
        assertEquals(2,terminals.list(admin,new TerminalFilter(null,null,null,null,null,"HISTORY",0,20)).totalElements());
        assertEquals(2,terminals.list(tester,new TerminalFilter(null,null,null,null,null,"CATALOG",0,20)).totalElements());
        assertEquals("DEACTIVATED",terminals.delete(admin,own).deletionMode());
    }
    void history(UUID actor,UUID terminal) {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            UUID card=UUID.randomUUID(),id=UUID.randomUUID();
            jdbc.update("INSERT INTO test_cards(id,name,masked_pan,protected_payload,created_by) VALUES (?,'Synthetic','********1234',?,?)",card,new byte[]{1},admin.id());
            jdbc.update("INSERT INTO transactions(id,transaction_type,requested_by,terminal_id,test_card_id,amount_minor,transaction_snapshot) VALUES (?,'RETAIL',?,?,?,10000,'{}')",id,actor,terminal,card);
            jdbc.update("INSERT INTO transaction_processing(transaction_id) VALUES (?)",id);
            jdbc.update("INSERT INTO transaction_results(transaction_id,business_outcome) VALUES (?,'NOT_EVALUATED')",id);
        });
    }
    @Test void unusedSeededCatalogCanBeHardDeletedAndMidConflictIsStable() {
        assertEquals("MID_ALREADY_EXISTS",assertThrows(ApiException.class, () -> merchants.create(admin,new MerchantRequest("123456789012345","Duplicate","5411","Hanoi",null))).code());
        UUID merchantId=UUID.randomUUID(),terminalId=UUID.randomUUID();
        jdbc.update("INSERT INTO merchants(id,mid,name,mcc,location) VALUES (?,'999999999999999','Unused','5411','Hanoi')",merchantId);
        jdbc.update("INSERT INTO terminals(id,name,terminal_type,tid,merchant_id,location) VALUES (?,'Unused','POS','99999999',?,'Hanoi')",terminalId,merchantId);
        assertEquals("HARD",terminals.delete(admin,terminalId).deletionMode());
        assertEquals("HARD",merchants.delete(admin,merchantId).deletionMode());
    }
}
