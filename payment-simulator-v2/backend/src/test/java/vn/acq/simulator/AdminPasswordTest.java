package vn.acq.simulator;

import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.acq.simulator.auth.service.*;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.journal.repository.EventRepository;
import vn.acq.simulator.user.entity.User;
import vn.acq.simulator.user.repository.UserRepository;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class AdminPasswordTest {
    UserRepository users=mock(UserRepository.class);
    SessionTracker sessions=mock(SessionTracker.class);
    EventRepository events=mock(EventRepository.class);
    BCryptPasswordEncoder encoder=new BCryptPasswordEncoder(4);
    User admin;
    AdminPasswordService service;
    @BeforeEach void setup() {
        admin=new User();admin.setId(UUID.randomUUID());admin.setUsername("Admin");admin.setRole("ADMIN");
        admin.setPasswordHash(encoder.encode("Original!1"));
        when(users.lockById(admin.getId())).thenReturn(Optional.of(admin));
        when(users.lockByUsername("Admin")).thenReturn(Optional.of(admin));
        service=new AdminPasswordService(users,encoder,sessions,events,Clock.systemUTC(),"Admin");
        TransactionSynchronizationManager.initSynchronization();
    }
    @AfterEach void cleanup() { TransactionSynchronizationManager.clearSynchronization(); }
    SessionPrincipal principal() { return new SessionPrincipal(admin.getId(),admin.getRole(),admin.getAuthVersion()); }
    @Test void changeChecksCurrentPasswordAndRevokesOnlyAfterCommit() {
        service.change(principal(),"Original!1","Changed!2");
        assertTrue(encoder.matches("Changed!2",admin.getPasswordHash()));assertEquals(2L,admin.getAuthVersion());
        verifyNoInteractions(sessions);
        TransactionSynchronizationManager.getSynchronizations().forEach(s -> s.afterCommit());
        verify(sessions).invalidateUser(admin.getId());
        verify(events).save(argThat(e -> e.getEventType().equals("ADMIN_PASSWORD_CHANGED") && !e.getDetails().toString().contains("Changed!2")));
    }
    @Test void wrongCurrentPasswordDoesNotMutate() {
        assertThrows(ApiException.class,()->service.change(principal(),"Incorrect!1","Changed!2"));
        assertTrue(encoder.matches("Original!1",admin.getPasswordHash()));assertEquals(1L,admin.getAuthVersion());
        verifyNoInteractions(events,sessions);
    }
    @Test void rejectsTesterStalePrincipalAndInvalidNewPasswords() {
        assertThrows(ApiException.class,()->service.change(new SessionPrincipal(admin.getId(),"TESTER",1),"Original!1","Changed!2"));
        assertThrows(ApiException.class,()->service.change(new SessionPrincipal(admin.getId(),"ADMIN",0),"Original!1","Changed!2"));
        for(String value:List.of("short","space here","Unicodeệ1")) assertThrows(ApiException.class,()->service.change(principal(),"Original!1",value));
        assertEquals(1L,admin.getAuthVersion());verifyNoInteractions(events,sessions);
    }
    @Test void recoveryUsesConfiguredAdminWithoutOldPasswordAndAuditsNoSecret() {
        service.recover("Recovery!3");assertTrue(encoder.matches("Recovery!3",admin.getPasswordHash()));assertEquals(2L,admin.getAuthVersion());
        verify(events).save(argThat(e -> e.getEventType().equals("ADMIN_PASSWORD_RECOVERED") && !e.getDetails().toString().contains("Recovery!3")));
    }
    @Test void recoveryNeverChangesTesterOrLockedAccount() {
        admin.setRole("TESTER");assertThrows(ApiException.class,()->service.recover("Recovery!3"));
        admin.setRole("ADMIN");admin.setStatus("LOCKED");assertThrows(ApiException.class,()->service.recover("Recovery!3"));
        assertEquals(1L,admin.getAuthVersion());verifyNoInteractions(events,sessions);
    }
}
