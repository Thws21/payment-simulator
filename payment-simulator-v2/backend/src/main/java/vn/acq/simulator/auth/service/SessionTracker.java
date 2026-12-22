package vn.acq.simulator.auth.service;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

@Component
public class SessionTracker implements HttpSessionListener {
    public record SessionRevoked(String sessionId) {}
    private record Tracked(UUID userId,HttpSession session) {}
    private final ConcurrentHashMap<String,Tracked> sessions=new ConcurrentHashMap<>();
    private final ApplicationEventPublisher events;
    public SessionTracker(ApplicationEventPublisher events) { this.events=events; }
    public void register(UUID userId,HttpSession session) { sessions.put(session.getId(),new Tracked(userId,session)); }
    public boolean isLive(String id,SessionPrincipal principal,java.time.Instant now) {
        var tracked=sessions.get(id);if(tracked==null || principal==null || !tracked.userId().equals(principal.userId()))return false;
        try {
            var last=(java.time.Instant)tracked.session().getAttribute(SessionCookies.LAST_ACTIVITY);
            var context=tracked.session().getAttribute(org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
            return last!=null && now.isBefore(last.plus(SessionCookies.IDLE)) && context instanceof org.springframework.security.core.context.SecurityContext security
                && security.getAuthentication()!=null && principal.equals(security.getAuthentication().getPrincipal());
        } catch(IllegalStateException invalid) {return false;}
    }
    public void detach(HttpSession session) { remove(session.getId()); }
    public void invalidateUser(UUID userId) {
        sessions.values().stream().filter(value -> value.userId().equals(userId)).toList()
            .forEach(value -> invalidate(value.session()));
    }
    public void invalidate(HttpSession session) {
        if(session==null) return;
        String id=session.getId();
        try { session.invalidate(); } catch(IllegalStateException ignored) { /* đã hết hạn */ }
        remove(id);
    }
    private void remove(String id) {
        if(sessions.remove(id)!=null) events.publishEvent(new SessionRevoked(id));
    }
    @Override public void sessionDestroyed(HttpSessionEvent event) { remove(event.getSession().getId()); }
}
