package vn.acq.simulator.notification.config;
import java.net.URI;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.server.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.server.HandshakeInterceptor;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.notification.AuthorizedSessionRegistry;
@Component
public final class SessionHandshake implements HandshakeInterceptor {
    private final Set<String> origins;private final AuthorizedSessionRegistry sessions;
    public SessionHandshake(@Value("${acq.ws.allowed-origins:http://localhost:5173,http://127.0.0.1:5173,http://localhost:8082,http://127.0.0.1:8082}") String configured,AuthorizedSessionRegistry sessions) {
        this.sessions=sessions;var allowed=new HashSet<String>();
        for(String value:configured.split(",")) {
            String origin=value.trim();URI uri=URI.create(origin);
            if(!Set.of("http","https").contains(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null || uri.getRawQuery()!=null || uri.getRawFragment()!=null || !uri.getRawPath().isEmpty() || uri.getPort()>65535)throw new IllegalStateException("Invalid WebSocket origin configuration");
            allowed.add(origin);
        }
        if(allowed.isEmpty())throw new IllegalStateException("Missing WebSocket origins");origins=Set.copyOf(allowed);
    }
    public String[] allowedOrigins() {return origins.toArray(String[]::new);}
    @Override public boolean beforeHandshake(ServerHttpRequest request,ServerHttpResponse response,WebSocketHandler handler,Map<String,Object> attributes) {
        String origin=request.getHeaders().getOrigin();
        if(origin==null || !origins.contains(origin) || request.getURI().getRawQuery()!=null) {response.setStatusCode(HttpStatus.FORBIDDEN);return false;}
        if(request instanceof ServletServerHttpRequest servlet) {
            var http=servlet.getServletRequest();var session=http.getSession(false);
            if(http.getUserPrincipal() instanceof Authentication auth && auth.getPrincipal() instanceof SessionPrincipal principal && session!=null && sessions.authorized(session.getId(),principal)) {
                attributes.put("httpSessionId",session.getId());attributes.put("principal",principal);return true;
            }
        }
        response.setStatusCode(HttpStatus.UNAUTHORIZED);return false;
    }
    @Override public void afterHandshake(ServerHttpRequest request,ServerHttpResponse response,WebSocketHandler handler,Exception exception) {}
}
