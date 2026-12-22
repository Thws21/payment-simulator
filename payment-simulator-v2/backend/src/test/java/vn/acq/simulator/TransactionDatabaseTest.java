package vn.acq.simulator;

import java.time.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import vn.acq.simulator.card.crypto.CardPayloadCipher;
import vn.acq.simulator.card.service.*;
import vn.acq.simulator.card.dto.TestCardRequest;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.config.*;
import vn.acq.simulator.integration.napas.repository.StanCounterRepository;
import vn.acq.simulator.journal.service.*;
import vn.acq.simulator.merchant.dto.MerchantRequest;
import vn.acq.simulator.merchant.service.MerchantService;
import vn.acq.simulator.submission.service.SubmissionService;
import vn.acq.simulator.terminal.dto.CreateTerminalRequest;
import vn.acq.simulator.terminal.service.TerminalService;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.port.*;
import vn.acq.simulator.transaction.service.*;
import vn.acq.simulator.user.service.UserAccessService;

@DataJpaTest(showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation=Propagation.NOT_SUPPORTED)
@Import({DatabaseSafetyGuard.class,TransactionConfiguration.class,TransactionDatabaseTest.Fixture.class,
    UserAccessService.class,MerchantService.class,TerminalService.class,CardDataService.class,TestCardService.class,
    vn.acq.simulator.common.api.ResponseCatalog.class,
    CardPayloadCipher.class,CardMutationPolicy.class,AuditJournal.class,StanCounterRepository.class,SubmissionService.class,
    TransactionSubmissionService.class,TransactionLifecycleService.class,TransactionQueryService.class,
    ExecutionJournalService.class,JournalQueryService.class})
abstract class TransactionDatabaseTest {
    static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_transactions_test_v2");
    static { POSTGRES.start(); }
    static final String KEY=CardPayloadCipherTest.key();
    static final Instant START=Instant.parse("2026-12-10T00:00:00Z");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().split("\\?",2)[0]);p.add("spring.datasource.username",POSTGRES::getUsername);
        p.add("spring.datasource.password",POSTGRES::getPassword);p.add("acq.database-name",POSTGRES::getDatabaseName);
        p.add("acq.card-key", () -> KEY);p.add("acq.iso.acquirer-id", () -> "999999");
    }
    static final class MutableClock extends Clock {
        volatile Instant value=START;
        @Override public Instant instant() { return value; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(value,zone); }
    }
    static final class Notifications {
        final List<ExecutionJournalService.TransactionChanged> changes=new CopyOnWriteArrayList<>();
        final List<Boolean> committedVisibility=new CopyOnWriteArrayList<>();
        private final JdbcTemplate jdbc;
        private final PlatformTransactionManager manager;
        Notifications(JdbcTemplate jdbc,PlatformTransactionManager manager) { this.jdbc=jdbc;this.manager=manager; }
        @EventListener public void changed(ExecutionJournalService.TransactionChanged event) {
            var separate=new TransactionTemplate(manager);separate.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            committedVisibility.add(separate.execute(status -> jdbc.queryForObject("SELECT count(*) FROM events WHERE id=? AND transaction_id=?",Integer.class,event.eventId(),event.transactionId())==1));
            changes.add(event);
        }
    }
    @TestConfiguration static class Fixture {
        @Bean MutableClock clock() { return new MutableClock(); }
        @Bean Notifications notifications(JdbcTemplate jdbc,PlatformTransactionManager manager) { return new Notifications(jdbc,manager); }
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired MutableClock clock;
    @Autowired Notifications notifications;
    @Autowired TransactionSubmissionService transactions;
    @Autowired TransactionLifecycleService lifecycle;
    @Autowired TransactionQueryService queries;
    @Autowired SubmissionService submissions;
    @Autowired MerchantService merchants;
    @Autowired TerminalService terminals;
    @Autowired TestCardService cards;
    @MockitoBean ConnectionReadiness readiness;
    Actor admin,tester,other;
    UUID merchant,pos,atm,card;
    @BeforeEach void seed() {
        jdbc.execute("TRUNCATE users,merchants,stan_counters CASCADE");clock.value=START;
        org.mockito.Mockito.when(readiness.ready()).thenReturn(true);
        admin=actor("admin","ADMIN");tester=actor("tester","TESTER");other=actor("other","TESTER");
        merchant=merchants.create(admin,new MerchantRequest("123456789012345","Shop","5411","Hanoi",null)).id();
        pos=terminals.create(admin,new CreateTerminalRequest("POS","POS original","12345678",merchant,null,null,null,"Hanoi")).id();
        atm=terminals.create(admin,new CreateTerminalRequest("ATM","ATM original","87654321",null,"Operator","123456789012345","6011","Hanoi")).id();
        card=cards.create(admin,new TestCardRequest("Shared",CardDatabaseTest.PAN,CardDatabaseTest.EXPIRY,CardDatabaseTest.TRACK,null)).id();
        cards.assign(admin,card,tester.id());
        notifications.changes.clear();notifications.committedVisibility.clear();
    }
    Actor actor(String username,String role) {
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,?,?,'placeholder',?)",id,username,username,role);return new Actor(id,role);
    }
    CreateTransactionRequest retail() { return new CreateTransactionRequest("RETAIL",pos,card,"10000"); }
    UUID anotherCard(Actor owner) {
        String pan="9999990000000022";
        UUID id=cards.create(admin,new TestCardRequest("Another card",pan,CardDatabaseTest.EXPIRY,pan+"="+CardDatabaseTest.EXPIRY+"10100000000000",null)).id();
        if(!owner.isAdmin()) cards.assign(admin,id,owner.id());
        return id;
    }
    UUID create(CreateTransactionRequest request) { return transactions.create(tester,UUID.randomUUID().toString(),request).data().transactionId(); }
    long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM "+table,Long.class); }
    ValidatedResponse response(UUID id,String code,ValidatedResponse.Outcome outcome,String fingerprint) {
        var context=queries.detail(tester,id,Locale.ENGLISH).isoContext();
        return new ValidatedResponse(id,context.stan(),context.rrn(),"0210",code,outcome,null,
            Map.of("2",CardDatabaseTest.PAN,"35",CardDatabaseTest.TRACK,"39",code,"11",context.stan(),"37",context.rrn(),
                "52","synthetic-pin-block","128","synthetic-mac"),fingerprint.repeat(64));
    }
    void begin(UUID id,UUID token) { lifecycle.beginSend(id,token,Map.of("2",CardDatabaseTest.PAN,"35",CardDatabaseTest.TRACK,"3","000000"),clock.instant()); }
}
