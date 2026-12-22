package vn.acq.simulator.auth.service;

import java.time.Clock;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.journal.entity.Event;
import vn.acq.simulator.journal.repository.EventRepository;
import vn.acq.simulator.user.entity.User;
import vn.acq.simulator.user.repository.UserRepository;

@Service
@Transactional
public class AdminPasswordService {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final SessionTracker sessions;
    private final EventRepository events;
    private final Clock clock;
    private final String recoveryUsername;
    public AdminPasswordService(UserRepository users,PasswordEncoder passwords,SessionTracker sessions,EventRepository events,
            Clock clock,@Value("${acq.demo.admin-username:Admin}") String recoveryUsername) {
        this.users=users;this.passwords=passwords;this.sessions=sessions;this.events=events;this.clock=clock;this.recoveryUsername=recoveryUsername;
    }
    public void change(SessionPrincipal principal,String currentPassword,String newPassword) {
        if(principal==null || !"ADMIN".equals(principal.role())) throw new ApiException("ACCESS_DENIED");
        User user=activeAdmin(users.lockById(principal.userId()).orElseThrow(()->new ApiException("AUTHENTICATION_REQUIRED")));
        if(user.getAuthVersion()!=principal.authVersion()) throw new ApiException("AUTHENTICATION_REQUIRED");
        PasswordPolicy.validate(currentPassword);PasswordPolicy.validate(newPassword);
        if(!passwords.matches(currentPassword,user.getPasswordHash())) throw new ApiException("CURRENT_PASSWORD_INCORRECT");
        update(user,newPassword,"ADMIN_PASSWORD_CHANGED",true);
    }
    public void recover(String password) {
        PasswordPolicy.validate(password);
        User user=activeAdmin(users.lockByUsername(recoveryUsername).orElseThrow(()->new ApiException("ADMIN_RECOVERY_UNAVAILABLE")));
        if(!recoveryUsername.equals(user.getUsername())) throw new ApiException("ADMIN_RECOVERY_UNAVAILABLE");
        update(user,password,"ADMIN_PASSWORD_RECOVERED",false);
    }
    private User activeAdmin(User user) {
        if(!"ADMIN".equals(user.getRole()) || !"ACTIVE".equals(user.getStatus())) throw new ApiException("ACCESS_DENIED");
        return user;
    }
    private void update(User user,String password,String action,boolean web) {
        user.setPasswordHash(passwords.encode(password));user.setAuthVersion(Math.incrementExact(user.getAuthVersion()));user.setUpdatedAt(clock.instant());
        Event event=new Event();event.setEventType(action);event.setActorId(web?user.getId():null);
        event.setDetails(Map.of("userId",user.getId().toString(),"source",web?"WEB":"SERVER_SCRIPT"));event.setOccurredAt(clock.instant());events.save(event);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { sessions.invalidateUser(user.getId()); }
        });
    }
}
