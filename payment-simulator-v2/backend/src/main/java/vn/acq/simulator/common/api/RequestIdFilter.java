package vn.acq.simulator.common.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {
    private static final String ATTRIBUTE=RequestIdFilter.class.getName()+".id";
    public static String requestId(HttpServletRequest request) {
        if(request.getAttribute(ATTRIBUTE)==null) request.setAttribute(ATTRIBUTE,UUID.randomUUID().toString());
        return (String)request.getAttribute(ATTRIBUTE);
    }
    public static Locale locale(HttpServletRequest request) {
        String accept=request.getHeader("Accept-Language");
        if(accept==null) return Locale.forLanguageTag("vi");
        try {
            Locale match=Locale.lookup(Locale.LanguageRange.parse(accept),java.util.List.of(Locale.forLanguageTag("vi"),Locale.ENGLISH));
            return match==null?Locale.forLanguageTag("vi"):match;
        } catch(IllegalArgumentException ignored) { return Locale.forLanguageTag("vi"); }
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
        response.setHeader("X-Request-ID",requestId(request));
        response.setHeader("Cache-Control","no-store");
        response.setHeader("Vary","Accept-Language");
        chain.doFilter(request,response);
    }
}
