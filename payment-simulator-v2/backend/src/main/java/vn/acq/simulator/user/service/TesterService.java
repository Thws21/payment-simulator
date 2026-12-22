package vn.acq.simulator.user.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.acq.simulator.auth.service.PasswordPolicy;
import vn.acq.simulator.auth.service.SessionTracker;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.persistence.UniqueConstraint;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.journal.service.AuditJournal;
import vn.acq.simulator.user.dto.*;
import vn.acq.simulator.user.entity.User;
import vn.acq.simulator.user.mapper.TesterMapper;
import vn.acq.simulator.user.repository.UserRepository;

@Service
@Transactional
public class TesterService {
    public record Deletion(UUID id,String deletionMode) {}
    public record State(UUID id,String status) {}
    private final UserRepository users;
    private final UserAccessService access;
    private final PasswordEncoder passwords;
    private final SessionTracker sessions;
    private final AuditJournal audit;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    public TesterService(UserRepository users,UserAccessService access,PasswordEncoder passwords,SessionTracker sessions,
            AuditJournal audit,JdbcTemplate jdbc,Clock clock) {
        this.users=users;this.access=access;this.passwords=passwords;this.sessions=sessions;
        this.audit=audit;this.jdbc=jdbc;this.clock=clock;
    }
    private void admin(Actor actor) { if(!access.requireActive(actor.id()).isAdmin()) throw new ApiException("ACCESS_DENIED"); }
    private User locked(UUID id) {
        return users.lockById(id).filter(user -> "TESTER".equals(user.getRole())).orElseThrow(() -> new ApiException("TESTER_NOT_FOUND"));
    }
    private void editable(User user) { if("DELETED".equals(user.getStatus())) throw new ApiException("TESTER_ALREADY_DELETED"); }
    @Transactional(readOnly=true)
    public TesterResponse get(Actor actor,UUID id) {
        admin(actor);return TesterMapper.response(users.findById(id).filter(user -> "TESTER".equals(user.getRole()))
            .orElseThrow(() -> new ApiException("TESTER_NOT_FOUND")));
    }
    @Transactional(readOnly=true)
    public PageResponse<TesterResponse> list(Actor actor,String status,String keyword,int page,int size) {
        admin(actor);
        if(status!=null && !List.of("ACTIVE","LOCKED","DELETED").contains(status)) throw new ApiException("INVALID_REQUEST");
        String pattern=InputRules.contains(keyword);
        var result=users.findAll((root,query,cb) -> cb.and(cb.equal(root.get("role"),"TESTER"),
            status==null?cb.notEqual(root.get("status"),"DELETED"):cb.equal(root.get("status"),status),
            cb.or(cb.like(cb.lower(root.get("username")),pattern,'\\'),cb.like(cb.lower(root.get("displayName")),pattern,'\\'))),InputRules.page(page,size,"createdAt"));
        return PageResponse.of(result.map(TesterMapper::response));
    }
    public TesterResponse create(Actor actor,CreateTesterRequest input) {
        admin(actor);
        if(users.findByUsername(input.username()).isPresent()) throw new ApiException("USERNAME_ALREADY_EXISTS");
        User user=new User();user.setUsername(input.username());user.setDisplayName(input.displayName());
        user.setPasswordHash(passwords.encode(input.password()));user.setRole("TESTER");user.setCreatedBy(actor.id());
        user.setCreatedAt(clock.instant());user.setUpdatedAt(clock.instant());
        try { users.saveAndFlush(user); }
        catch(DataIntegrityViolationException error) {
            if(UniqueConstraint.matches(error,"users_username_key")) throw new ApiException("USERNAME_ALREADY_EXISTS");
            throw error;
        }
        audit.catalogChange(actor,"TESTER",user.getId(),"CREATED",List.of("username","displayName","password"));
        return TesterMapper.response(user);
    }
    public TesterResponse update(Actor actor,UUID id,UpdateTesterRequest input) {
        admin(actor);User user=locked(id);editable(user);user.setDisplayName(input.displayName());user.setUpdatedAt(clock.instant());
        audit.catalogChange(actor,"TESTER",id,"UPDATED",List.of("displayName"));return TesterMapper.response(user);
    }
    public State lock(Actor actor,UUID id) {
        admin(actor);User user=locked(id);editable(user);
        if(!"LOCKED".equals(user.getStatus())) {
            user.setStatus("LOCKED");revoke(user);audit.catalogChange(actor,"TESTER",id,"LOCKED",List.of("status"));
        }
        return new State(id,user.getStatus());
    }
    public State unlock(Actor actor,UUID id) {
        admin(actor);User user=locked(id);editable(user);
        if(!"ACTIVE".equals(user.getStatus())) {
            user.setStatus("ACTIVE");user.setUpdatedAt(clock.instant());audit.catalogChange(actor,"TESTER",id,"UNLOCKED",List.of("status"));
        }
        return new State(id,user.getStatus());
    }
    public void resetPassword(Actor actor,UUID id,String password) {
        admin(actor);PasswordPolicy.validate(password);User user=locked(id);editable(user);
        user.setPasswordHash(passwords.encode(password));revoke(user);audit.catalogChange(actor,"TESTER",id,"PASSWORD_RESET",List.of("password"));
    }
    private void revoke(User user) {
        user.setAuthVersion(Math.incrementExact(user.getAuthVersion()));user.setUpdatedAt(clock.instant());
        invalidateAfterCommit(user.getId());
    }
    private void invalidateAfterCommit(UUID id) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { sessions.invalidateUser(id); }
        });
    }
    public Deletion delete(Actor actor,UUID id) {
        admin(actor);User user=locked(id);editable(user);
        if(!"LOCKED".equals(user.getStatus())) throw new ApiException("TESTER_MUST_BE_LOCKED");
        boolean referenced=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM transactions WHERE requested_by=?
                UNION ALL SELECT 1 FROM submissions WHERE actor_id=?
                UNION ALL SELECT 1 FROM test_cards WHERE created_by=? OR assigned_tester_id=?
                UNION ALL SELECT 1 FROM users WHERE created_by=?
                UNION ALL SELECT 1 FROM events WHERE actor_id=? OR details->>'userId'=?
                UNION ALL SELECT 1 FROM transaction_reviews WHERE reviewed_by=?)
            """,Boolean.class,id,id,id,id,id,id,id.toString(),id));
        String mode;
        if(referenced) {
            user.setStatus("DELETED");user.setDeletedAt(clock.instant());revoke(user);mode="SOFT";
        } else {
            users.delete(user);users.flush();invalidateAfterCommit(id);mode="HARD";
        }
        audit.catalogChange(actor,"TESTER",id,"DELETED",List.of("status"));
        return new Deletion(id,mode);
    }
}
