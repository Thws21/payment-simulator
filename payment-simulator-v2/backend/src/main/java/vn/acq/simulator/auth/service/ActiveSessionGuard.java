package vn.acq.simulator.auth.service;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import vn.acq.simulator.user.service.UserAccessService;

@Component
public class ActiveSessionGuard extends OncePerRequestFilter {
    private final UserAccessService users;
    private final SessionTracker sessions;
    private final SessionCookies cookies;
    private final Clock clock;
    public ActiveSessionGuard(UserAccessService users,SessionTracker sessions,SessionCookies cookies,Clock clock) {
        this.users=users;this.sessions=sessions;this.cookies=cookies;this.clock=clock;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        var session=request.getSession(false);
        boolean valid=false;
        if(authentication!=null && authentication.getPrincipal() instanceof SessionPrincipal principal) {
            Instant last=session==null?null:(Instant)session.getAttribute(SessionCookies.LAST_ACTIVITY);
            valid=last!=null && clock.instant().isBefore(last.plus(SessionCookies.IDLE))
                && users.matchesActive(principal.userId(),principal.authVersion(),principal.role());
            if(!valid) {
                sessions.invalidate(session); SecurityContextHolder.clearContext(); cookies.clear(response);
            }
        }
        // Cookie phải được ghi trước khi controller commit response. WS không gia hạn idle.
        if(valid && !request.getRequestURI().equals("/ws")) {
            session.setAttribute(SessionCookies.LAST_ACTIVITY,clock.instant());
            cookies.refresh(response,session.getId());
        }
        chain.doFilter(request,response);
    }
}
