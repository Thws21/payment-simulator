package vn.acq.simulator.auth.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Service;
import vn.acq.simulator.auth.dto.*;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.user.entity.User;
import vn.acq.simulator.user.repository.UserRepository;

@Service
public class SessionAuthenticationService {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final SecurityContextRepository contexts;
    private final CsrfTokenRepository csrf;
    private final SessionTracker sessions;
    private final SessionCookies cookies;
    private final Clock clock;
    private final String dummyHash;
    public SessionAuthenticationService(UserRepository users,PasswordEncoder passwords,SecurityContextRepository contexts,
            CsrfTokenRepository csrf,SessionTracker sessions,SessionCookies cookies,Clock clock) {
        this.users=users;this.passwords=passwords;this.contexts=contexts;this.csrf=csrf;
        this.sessions=sessions;this.cookies=cookies;this.clock=clock;
        dummyHash=passwords.encode(java.util.UUID.randomUUID().toString());
    }
    public CurrentUserResponse login(LoginRequest input,HttpServletRequest request,HttpServletResponse response) {
        PasswordPolicy.validate(input.password());
        String username=input.username()==null?"":input.username().trim();
        if(!username.matches("[A-Za-z0-9._-]{3,50}")) throw new ApiException("INVALID_REQUEST");
        User user=users.findByUsername(username).orElse(null);
        boolean valid=passwords.matches(input.password(),user==null?dummyHash:user.getPasswordHash());
        if(!valid || user==null) throw new ApiException("LOGIN_FAILED","INVALID_CREDENTIALS");
        if("LOCKED".equals(user.getStatus())) throw new ApiException("LOGIN_FAILED","ACCOUNT_LOCKED");
        if("DELETED".equals(user.getStatus())) throw new ApiException("LOGIN_FAILED","ACCOUNT_DELETED");
        if(!"ACTIVE".equals(user.getStatus())) throw new ApiException("LOGIN_FAILED","INVALID_CREDENTIALS");
        // Đóng đúng phiên đang dùng khi đăng nhập lại/đổi tài khoản, không tác động các máy khác.
        var session=request.getSession(true);
        sessions.detach(session);
        request.changeSessionId();
        session.setMaxInactiveInterval(Math.toIntExact(SessionCookies.IDLE.toSeconds()));
        session.setAttribute(SessionCookies.LAST_ACTIVITY,clock.instant());
        var principal=new SessionPrincipal(user.getId(),user.getRole(),user.getAuthVersion());
        var authentication=UsernamePasswordAuthenticationToken.authenticated(principal,null,List.of(new SimpleGrantedAuthority("ROLE_"+user.getRole())));
        var context=SecurityContextHolder.createEmptyContext(); context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context); contexts.saveContext(context,request,response);
        csrf.saveToken(null,request,response);
        sessions.register(user.getId(),session); cookies.refresh(response,session.getId());
        return dto(user);
    }
    public CurrentUserResponse current(SessionPrincipal principal) {
        User user=users.findById(principal.userId()).orElseThrow(() -> new ApiException("AUTHENTICATION_REQUIRED"));
        return dto(user);
    }
    public void logout(HttpServletRequest request,HttpServletResponse response) {
        csrf.saveToken(null,request,response);
        sessions.invalidate(request.getSession(false)); SecurityContextHolder.clearContext(); cookies.clear(response);
    }
    private CurrentUserResponse dto(User user) { return new CurrentUserResponse(user.getId(),user.getUsername(),user.getDisplayName(),user.getRole()); }
}
