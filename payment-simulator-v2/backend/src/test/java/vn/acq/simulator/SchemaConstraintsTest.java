package vn.acq.simulator;

import java.util.Map;
import java.util.UUID;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import vn.acq.simulator.transaction.entity.Transaction;
import vn.acq.simulator.transaction.entity.TransactionProcessing;
import vn.acq.simulator.transaction.entity.TransactionResult;
import vn.acq.simulator.config.DatabaseSafetyGuard;
import vn.acq.simulator.integration.napas.repository.StanCounterRepository;
import vn.acq.simulator.transaction.repository.TransactionRepository;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers
@Import({DatabaseSafetyGuard.class, StanCounterRepository.class})
class SchemaConstraintsTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
        .withDatabaseName("acq_mapping_test_v2");
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().split("\\?", 2)[0]);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        properties.add("acq.database-name", POSTGRES::getDatabaseName);
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired StanCounterRepository counters;
    @Autowired TransactionRepository transactions;
    UUID actor, terminal, card;
    TransactionTemplate tx;

    @BeforeEach void seedOnlyDisposableDatabase() {
        tx = new TransactionTemplate(manager);
        jdbc.execute("TRUNCATE users, merchants, stan_counters CASCADE");
        actor = UUID.randomUUID(); terminal = UUID.randomUUID(); card = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?, 'Tester','Tester','not-a-real-password','TESTER')", actor);
        UUID merchant = UUID.randomUUID();
        jdbc.update("INSERT INTO merchants(id,mid,name,mcc,location) VALUES (?,'123456789012345','Merchant','5411','Hanoi')", merchant);
        jdbc.update("INSERT INTO terminals(id,name,terminal_type,tid,merchant_id,location) VALUES (?,'POS','POS','12345678',?,'Hanoi')", terminal, merchant);
        jdbc.update("INSERT INTO test_cards(id,name,masked_pan,protected_payload,created_by) VALUES (?,'Synthetic','********1234',?,?)", card, new byte[]{1,2,3}, actor);
    }

    UUID accepted() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO transactions(id,transaction_type,requested_by,terminal_id,test_card_id,amount_minor,transaction_snapshot) VALUES (?,'RETAIL',?,?,?,10000,'{}')", id, actor, terminal, card);
        jdbc.update("INSERT INTO transaction_processing(transaction_id) VALUES (?)", id);
        jdbc.update("INSERT INTO transaction_results(transaction_id,business_outcome) VALUES (?,'NOT_EVALUATED')", id);
        return id;
    }

    @Test void validatesThirteenTablesAndPostgresStorageTypes() {
        assertEquals(13L, jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE' AND table_name <> 'flyway_schema_history'", Long.class));
        assertEquals("bytea", jdbc.queryForObject("SELECT udt_name FROM information_schema.columns WHERE table_name='test_cards' AND column_name='protected_payload'", String.class));
        assertEquals("jsonb", jdbc.queryForObject("SELECT udt_name FROM information_schema.columns WHERE table_name='transactions' AND column_name='transaction_snapshot'", String.class));
        jdbc.update("INSERT INTO users(username,display_name,password_hash,role) VALUES ('tester','Other','placeholder','TESTER')");
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM users", Integer.class));
        assertThrows(RuntimeException.class, () -> jdbc.update("INSERT INTO users(username,display_name,password_hash,role) VALUES ('Tester','Other','placeholder','TESTER')"));
    }

    @Test void persistsAndReloadsThreeRowJpaAggregate() {
        UUID id = tx.execute(status -> {
            Transaction transaction = new Transaction();
            transaction.setTransactionType("RETAIL"); transaction.setRequestedBy(actor);
            transaction.setTerminalId(terminal); transaction.setTestCardId(card);
            transaction.setAmountMinor(10000L); transaction.setTransactionSnapshot(Map.of("terminalName", "POS"));
            em.persist(transaction);
            TransactionProcessing processing = new TransactionProcessing(); processing.setTransaction(transaction); em.persist(processing);
            TransactionResult result = new TransactionResult(); result.setTransaction(transaction); result.setBusinessOutcome("NOT_EVALUATED"); em.persist(result);
            em.flush(); em.clear();
            assertEquals(transaction.getId(), em.find(TransactionProcessing.class, transaction.getId()).getTransaction().getId());
            assertEquals("POS", em.find(Transaction.class, transaction.getId()).getTransactionSnapshot().get("terminalName"));
            return transaction.getId();
        });
        assertNotNull(id);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM transaction_results WHERE transaction_id=?", Integer.class, id));
    }

    @Test void missingRowsAndInvalidAmountsRollbackEntireAggregate() {
        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(status -> {
            UUID id = accepted();
            jdbc.update("DELETE FROM transaction_results WHERE transaction_id=?", id);
        }));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM transactions", Integer.class));
        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(status -> {
            UUID id = accepted(); jdbc.update("UPDATE transactions SET amount_minor=NULL WHERE id=?", id);
        }));
    }

    @Test void cannotRemoveProjectionFromExistingTransaction() {
        UUID id = tx.execute(status -> accepted());
        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(status -> jdbc.update("DELETE FROM transaction_processing WHERE transaction_id=?", id)));
        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(status -> jdbc.update("DELETE FROM transaction_results WHERE transaction_id=?", id)));
    }

    @Test void preventsNullAtmConfigurationAndInvalidOutcome() {
        assertThrows(RuntimeException.class, () -> jdbc.update("INSERT INTO terminals(name,terminal_type,tid,location) VALUES ('ATM','ATM','87654321','Hanoi')"));
        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(status -> {
            UUID id=accepted(); jdbc.update("UPDATE transaction_results SET business_outcome='APPROVED' WHERE transaction_id=?", id);
        }));
    }

    @Test void immutableJournalAndIdempotencyReceipt() {
        UUID id = tx.execute(status -> accepted());
        UUID key = UUID.randomUUID();
        jdbc.update("INSERT INTO submissions(actor_id,idempotency_key,command_type,request_hash,transaction_id,result_snapshot) VALUES (?,?,'CREATE_TRANSACTION',?,?, '{}')", actor,key,"a".repeat(64),id);
        assertThrows(RuntimeException.class, () -> jdbc.update("INSERT INTO submissions(actor_id,idempotency_key,command_type,request_hash,transaction_id,result_snapshot) VALUES (?,?,'CREATE_TRANSACTION',?,?, '{}')", actor,key,"b".repeat(64),id));
        assertThrows(RuntimeException.class, () -> jdbc.update("DELETE FROM submissions WHERE actor_id=?", actor));
        jdbc.update("INSERT INTO events(transaction_id,event_type) VALUES (?,'ACCEPTED')", id);
        assertThrows(RuntimeException.class, () -> jdbc.update("UPDATE events SET event_type='CHANGED' WHERE transaction_id=?", id));
        assertThrows(RuntimeException.class, () -> jdbc.update("DELETE FROM users WHERE id=?", actor));
    }

    @Test void stanIsAtomicDurableBoundedAndResetsOnNextUtcDay() throws Exception {
        LocalDate day = LocalDate.of(2026,12,10);
        var values = new HashSet<Integer>();
        try (var workers = Executors.newFixedThreadPool(8)) {
            var jobs = new ArrayList<Future<Integer>>();
            for (int i=0;i<40;i++) jobs.add(workers.submit(() -> counters.next(day).orElseThrow()));
            for (var job : jobs) assertTrue(values.add(job.get()));
        }
        assertEquals(40, values.size());
        assertEquals(41, counters.next(day).orElseThrow());
        jdbc.update("UPDATE stan_counters SET last_value=999998 WHERE utc_day=?", day);
        assertEquals(999999, counters.next(day).orElseThrow());
        assertTrue(counters.next(day).isEmpty());
        assertEquals(1, counters.next(day.plusDays(1)).orElseThrow());
        // Repository mới vẫn tiếp tục số đã commit trong DB.
        int nextAfterReload = tx.execute(status -> new StanCounterRepository(em).next(day.plusDays(1)).orElseThrow());
        assertEquals(2, nextAfterReload);
    }

    @Test void parentLockSerializesConcurrentUpdates() throws Exception {
        UUID id = tx.execute(status -> accepted());
        var locked = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> tx.executeWithoutResult(status -> {
                transactions.lockById(id).orElseThrow(); locked.countDown();
                try { assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS)); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
            }));
            assertTrue(locked.await(5, java.util.concurrent.TimeUnit.SECONDS));
            var second = workers.submit(() -> tx.executeWithoutResult(status -> {
                jdbc.execute("SET LOCAL lock_timeout='150ms'"); transactions.lockById(id).orElseThrow();
            }));
            assertThrows(java.util.concurrent.ExecutionException.class, () -> second.get(3, java.util.concurrent.TimeUnit.SECONDS));
            release.countDown(); first.get(3, java.util.concurrent.TimeUnit.SECONDS);
        } finally { release.countDown(); }
    }

    @Test void responseNeedsSameTransactionValidInboundAndSingleApplication() {
        UUID id=tx.execute(status -> accepted());
        UUID other=tx.execute(status -> accepted());
        UUID inbound=UUID.randomUUID();
        jdbc.update("INSERT INTO messages(id,transaction_id,direction,mti,safe_fields,parse_status,fingerprint,observed_at) VALUES (?,?,'INBOUND','0210','{}','VALID',?,now())", inbound,other,"c".repeat(64));
        assertThrows(RuntimeException.class, () -> jdbc.update("INSERT INTO events(transaction_id,message_id,event_type) VALUES (?,?,'RESPONSE_APPLIED')",id,inbound));
        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO events(transaction_id,message_id,event_type) VALUES (?,?,'RESPONSE_APPLIED')",id,inbound);
            jdbc.update("UPDATE transaction_results SET business_outcome='APPROVED',result_message_id=? WHERE transaction_id=?",inbound,id);
            jdbc.update("UPDATE transaction_processing SET delivery_status='RESPONSE_RECEIVED',response_received_at=now() WHERE transaction_id=?",id);
        }));
        tx.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO events(transaction_id,message_id,event_type) VALUES (?,?,'RESPONSE_APPLIED')",other,inbound);
            jdbc.update("UPDATE transaction_results SET business_outcome='APPROVED',result_message_id=?,response_code='00' WHERE transaction_id=?",inbound,other);
            jdbc.update("UPDATE transaction_processing SET delivery_status='RESPONSE_RECEIVED',response_received_at=now() WHERE transaction_id=?",other);
        });
        assertThrows(RuntimeException.class, () -> jdbc.update("INSERT INTO events(transaction_id,message_id,event_type) VALUES (?,?,'RESPONSE_APPLIED')",other,inbound));
        assertThrows(RuntimeException.class, () -> jdbc.update("UPDATE messages SET safe_fields='{}' WHERE id=?",inbound));
        jdbc.update("INSERT INTO messages(transaction_id,direction,mti,safe_fields,parse_status,fingerprint,observed_at) VALUES (?,'INBOUND','0210','{}','VALID',?,now())",other,"c".repeat(64));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM messages WHERE fingerprint=?",Integer.class,"c".repeat(64)));
    }

    @Test void onlyOneReversalAndOneSendAttemptCanWinConcurrentWrites() throws Exception {
        UUID original=tx.execute(status -> accepted());
        try (var workers=Executors.newFixedThreadPool(2)) {
            var start=new java.util.concurrent.CountDownLatch(1);
            var tasks=new ArrayList<Future<Boolean>>();
            for(int i=0;i<2;i++) tasks.add(workers.submit(() -> {
                start.await();
                try {
                    tx.executeWithoutResult(status -> {
                        UUID id=UUID.randomUUID();
                        jdbc.update("INSERT INTO transactions(id,transaction_type,requested_by,terminal_id,test_card_id,original_transaction_id,amount_minor,transaction_snapshot) VALUES (?,'REVERSAL',?,?,?,?,10000,'{}')",id,actor,terminal,card,original);
                        jdbc.update("INSERT INTO transaction_processing(transaction_id) VALUES (?)",id);
                        jdbc.update("INSERT INTO transaction_results(transaction_id,reversal_outcome) VALUES (?,'NOT_EVALUATED')",id);
                    }); return true;
                } catch (org.springframework.dao.DataIntegrityViolationException conflict) { return false; }
            }));
            start.countDown();
            int won=0; for(var task:tasks) if(task.get(5,java.util.concurrent.TimeUnit.SECONDS)) won++;
            assertEquals(1,won);
        }
        jdbc.update("INSERT INTO send_attempts(transaction_id) VALUES (?)",original);
        assertThrows(RuntimeException.class, () -> jdbc.update("INSERT INTO send_attempts(transaction_id) VALUES (?)",original));
        tx.executeWithoutResult(status -> assertArrayEquals(new byte[]{1,2,3},em.find(vn.acq.simulator.card.entity.TestCard.class,card).getProtectedPayload()));
    }

    @Test void duplicateActorKeyRaceRollsBackLosingAggregate() throws Exception {
        UUID key=UUID.randomUUID();
        try(var workers=Executors.newFixedThreadPool(2)) {
            var start=new java.util.concurrent.CountDownLatch(1);
            var jobs=new ArrayList<Future<Boolean>>();
            for(int i=0;i<2;i++) jobs.add(workers.submit(() -> {
                start.await();
                try {
                    tx.executeWithoutResult(status -> {
                        UUID id=accepted();
                        jdbc.update("INSERT INTO submissions(actor_id,idempotency_key,command_type,request_hash,transaction_id,result_snapshot) VALUES (?,?,'CREATE_TRANSACTION',?,?,'{}')",actor,key,"d".repeat(64),id);
                    }); return true;
                } catch(org.springframework.dao.DataIntegrityViolationException conflict) { return false; }
            }));
            start.countDown();
            int won=0; for(var job:jobs) if(job.get(5,java.util.concurrent.TimeUnit.SECONDS)) won++;
            assertEquals(1,won);
        }
        for(String table:java.util.List.of("transactions","transaction_processing","transaction_results","submissions"))
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM "+table,Integer.class));
    }
}
