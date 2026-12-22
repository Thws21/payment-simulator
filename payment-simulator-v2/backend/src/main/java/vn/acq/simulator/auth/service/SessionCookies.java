package vn.acq.simulator.auth.service;

import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
public class SessionCookies {
    public static final Duration IDLE=Duration.ofDays(30);
    public static final String LAST_ACTIVITY=SessionCookies.class.getName()+".lastActivity";
    private final boolean secure;
    private final String name;
    public SessionCookies(@Value("${server.servlet.session.cookie.secure:false}") boolean secure,
                          @Value("${server.servlet.session.cookie.name:ACQV2SESSION}") String name) {
        this.secure=secure;this.name=name;
    }
    public void refresh(HttpServletResponse response,String sessionId) { write(response,sessionId,IDLE); }
    public void clear(HttpServletResponse response) { write(response,"",Duration.ZERO); }
    private void write(HttpServletResponse response,String value,Duration age) {
        response.addHeader(HttpHeaders.SET_COOKIE,ResponseCookie.from(name,value)
            .path("/").httpOnly(true).secure(secure).sameSite("Lax").maxAge(age).build().toString());
    }
}
