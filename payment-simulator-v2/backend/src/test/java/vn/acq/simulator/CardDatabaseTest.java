package vn.acq.simulator;

import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
import vn.acq.simulator.card.crypto.CardPayloadCipher;
import vn.acq.simulator.card.service.TestCardService;
import vn.acq.simulator.card.service.CardDataService;
import vn.acq.simulator.config.DatabaseSafetyGuard;
import vn.acq.simulator.user.service.UserAccessService;
import vn.acq.simulator.journal.service.AuditJournal;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.transaction.service.CardMutationPolicy;

@DataJpaTest(showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation=Propagation.NOT_SUPPORTED)
@Import({TestCardService.class,CardDataService.class,CardPayloadCipher.class,CardMutationPolicy.class,AuditJournal.class,
    UserAccessService.class,DatabaseSafetyGuard.class,CardDatabaseTest.Time.class})
abstract class CardDatabaseTest {
    @TestConfiguration static class Time { @Bean Clock clock() { return Clock.systemUTC(); } }
    // Singleton de test: Ryuk xóa container khi JVM kết thúc; không dùng volume/demo DB.
    static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_cards_test_v2");
    static { POSTGRES.start(); }
    static final String KEY=CardPayloadCipherTest.key();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().split("\\?",2)[0]);
        p.add("spring.datasource.username",POSTGRES::getUsername);p.add("spring.datasource.password",POSTGRES::getPassword);
        p.add("acq.database-name",POSTGRES::getDatabaseName);p.add("acq.card-key", () -> KEY);
    }
    @Autowired TestCardService cards;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    Actor admin,tester;
    static final String PAN="9999990000000014",EXPIRY="2912",TRACK=PAN+"="+EXPIRY+"10100000000000";
    @BeforeEach void seed() {
        jdbc.execute("TRUNCATE users,merchants CASCADE");
        admin=actor("admin","ADMIN");tester=actor("tester","TESTER");
    }
    Actor actor(String name,String role) {
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,?,?,'placeholder',?)",id,name,name,role);return new Actor(id,role);
    }
    void acceptWhileCardLocked(UUID card,Runnable afterLock) {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT id FROM test_cards WHERE id=? FOR UPDATE",UUID.class,card);
            afterLock.run();
            UUID merchant=UUID.randomUUID(),terminal=UUID.randomUUID(),id=UUID.randomUUID();
            jdbc.update("INSERT INTO merchants(id,mid,name,mcc,location) VALUES (?,'123456789012345','Merchant','5411','Hanoi')",merchant);
            jdbc.update("INSERT INTO terminals(id,name,terminal_type,tid,merchant_id,location) VALUES (?,'POS','POS','12345678',?,'Hanoi')",terminal,merchant);
            jdbc.update("INSERT INTO transactions(id,transaction_type,requested_by,terminal_id,test_card_id,amount_minor,transaction_snapshot) VALUES (?,'RETAIL',?,?,?,10000,'{}')",id,tester.id(),terminal,card);
            jdbc.update("INSERT INTO transaction_processing(transaction_id) VALUES (?)",id);
            jdbc.update("INSERT INTO transaction_results(transaction_id,business_outcome) VALUES (?,'NOT_EVALUATED')",id);
        });
    }
}
