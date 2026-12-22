package vn.acq.simulator;

import java.util.UUID;
import java.time.Clock;
import java.util.Map;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import vn.acq.simulator.auth.service.SessionTracker;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.config.DatabaseSafetyGuard;
import vn.acq.simulator.config.PasswordConfiguration;
import vn.acq.simulator.user.service.TesterService;
import vn.acq.simulator.user.service.UserAccessService;
import vn.acq.simulator.user.dto.CreateTesterRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation=Propagation.NOT_SUPPORTED)
@Testcontainers
@Import({TesterService.class,UserAccessService.class,PasswordConfiguration.class,DatabaseSafetyGuard.class,
    vn.acq.simulator.journal.service.AuditJournal.class,TesterManagementTest.Time.class})
class TesterManagementTest {
    @Test void assignedCardPreventsHardDeletionOfTester() {
        var tester=service.create(admin,new CreateTesterRequest("AssignedTester","Assigned tester","password123"));
        jdbc.update("INSERT INTO test_cards(id,name,masked_pan,protected_payload,created_by,assigned_tester_id) VALUES (?,'Assigned card','************1234',?, ?, ?)",
            UUID.randomUUID(),new byte[]{1},admin.id(),tester.id());
        service.lock(admin,tester.id());
        assertEquals("SOFT",service.delete(admin,tester.id()).deletionMode());
        assertEquals("DELETED",jdbc.queryForObject("SELECT status FROM users WHERE id=?",String.class,tester.id()));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM test_cards WHERE assigned_tester_id=?",Integer.class,tester.id()));
    }
    @TestConfiguration static class Time { @Bean Clock clock() { return Clock.systemUTC(); } }
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("acq_testers_test_v2");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl().split("\\?",2)[0]);
        p.add("spring.datasource.username",POSTGRES::getUsername); p.add("spring.datasource.password",POSTGRES::getPassword);
        p.add("acq.database-name",POSTGRES::getDatabaseName);
    }
    @Autowired TesterService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @MockitoBean SessionTracker sessions;
    Actor admin;
    @BeforeEach void seed() {
        jdbc.execute("TRUNCATE users CASCADE");
        admin=new Actor(UUID.randomUUID(),"ADMIN");
        jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role) VALUES (?,'admin','Admin',?,'ADMIN')",admin.id(),passwords.encode("password123"));
    }
    @Test void createIsCaseSensitiveAndResetDoesNotUnlockOrKeepOldSessions() {
        var tester=service.create(admin,new CreateTesterRequest("Tester","Tester","password123"));
        service.create(admin,new CreateTesterRequest("tester","Other","password123"));
        assertEquals(1L,version(tester.id()));
        service.lock(admin,tester.id()); assertEquals(2L,version(tester.id()));
        service.lock(admin,tester.id()); assertEquals(2L,version(tester.id()));
        service.resetPassword(admin,tester.id(),"newpassword123"); assertEquals(3L,version(tester.id()));
        assertEquals("LOCKED",service.get(admin,tester.id()).status());
        service.unlock(admin,tester.id()); assertEquals(3L,version(tester.id()));
        assertEquals("ACTIVE",service.get(admin,tester.id()).status());
        verify(sessions,times(2)).invalidateUser(tester.id());
        String hash=jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?",String.class,tester.id());
        assertTrue(passwords.matches("newpassword123",hash)); assertFalse(passwords.matches("password123",hash));
        String audit=jdbc.queryForObject("SELECT jsonb_agg(details)::text FROM events",String.class);
        assertFalse(audit.contains("password123")); assertFalse(audit.contains(hash));
    }
    @Test void referencedTesterIsSoftDeletedAndUsernameRemainsReserved() {
        var tester=service.create(admin,new CreateTesterRequest("Tester","Tester","password123"));
        assertEquals("TESTER_MUST_BE_LOCKED",assertThrows(ApiException.class, () -> service.delete(admin,tester.id())).code());
        service.lock(admin,tester.id());
        assertEquals("SOFT",service.delete(admin,tester.id()).deletionMode());
        assertEquals("DELETED",service.get(admin,tester.id()).status());
        assertEquals("USERNAME_ALREADY_EXISTS",assertThrows(ApiException.class, () -> service.create(admin,new CreateTesterRequest("Tester","New","password123"))).code());
        assertEquals("TESTER_ALREADY_DELETED",assertThrows(ApiException.class, () -> service.unlock(admin,tester.id())).code());
    }
    @Test void lockedTesterWithoutDependenciesCanBeHardDeletedAndAdminIsProtected() {
        UUID id=UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role,status) VALUES (?,'unused','Unused','placeholder','TESTER','LOCKED')",id);
        assertEquals("HARD",service.delete(admin,id).deletionMode());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM users WHERE id=?",Integer.class,id));
        assertEquals("TESTER_NOT_FOUND",assertThrows(ApiException.class, () -> service.lock(admin,admin.id())).code());
        var tester=service.create(admin,new CreateTesterRequest("Tester","Tester","password123"));
        assertEquals("ACCESS_DENIED",assertThrows(ApiException.class, () -> service.get(new Actor(tester.id(),"ADMIN"),tester.id())).code());
    }
    long version(UUID id) { return jdbc.queryForObject("SELECT auth_version FROM users WHERE id=?",Long.class,id); }
}
