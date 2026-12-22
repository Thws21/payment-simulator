package vn.acq.simulator.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.*;
import vn.acq.simulator.auth.service.ActiveSessionGuard;
import vn.acq.simulator.auth.service.SessionTracker;
import vn.acq.simulator.common.api.*;

@Configuration(proxyBeanMethods=false)
public class SessionSecurityConfiguration {
    @Bean public Clock clock() { return Clock.systemUTC(); }
    @Bean public SecurityContextRepository securityContexts() { return new HttpSessionSecurityContextRepository(); }
    @Bean public CsrfTokenRepository csrfTokens() {
        var repository=new HttpSessionCsrfTokenRepository(); repository.setHeaderName("X-CSRF-TOKEN"); return repository;
    }
    @Bean public ServletListenerRegistrationBean<SessionTracker> sessionListener(SessionTracker tracker) {
        return new ServletListenerRegistrationBean<>(tracker);
    }
    @Bean public FilterRegistrationBean<ActiveSessionGuard> guardRegistration(ActiveSessionGuard guard) {
        var registration=new FilterRegistrationBean<>(guard); registration.setEnabled(false); return registration;
    }
    @Bean public SecurityFilterChain sessionSecurity(HttpSecurity http,SecurityContextRepository contexts,CsrfTokenRepository csrf,
            ActiveSessionGuard guard,ApiResponseFactory responses,ObjectMapper json) throws Exception {
        http.securityContext(context -> context.securityContextRepository(contexts).requireExplicitSave(true))
            .csrf(config -> config.csrfTokenRepository(csrf))
            .formLogin(AbstractHttpConfigurer::disable).httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable).requestCache(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(org.springframework.http.HttpMethod.GET,"/healthz").permitAll()
                .requestMatchers("/api/v1/auth/csrf","/api/v1/auth/login").permitAll()
                .anyRequest().authenticated())
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request,response,exception) -> write("AUTHENTICATION_REQUIRED",request,response,responses,json))
                .accessDeniedHandler((request,response,exception) -> write(exception instanceof CsrfException?"CSRF_INVALID":"ACCESS_DENIED",request,response,responses,json)))
            .addFilterAfter(guard,SecurityContextHolderFilter.class);
        return http.build();
    }
    private static void write(String code,HttpServletRequest request,HttpServletResponse response,ApiResponseFactory factory,ObjectMapper json) throws IOException {
        var result=factory.error(code,null,RequestIdFilter.locale(request),RequestIdFilter.requestId(request),null,null);
        response.setStatus(result.getStatusCode().value()); response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8"); response.setHeader("Cache-Control","no-store");
        json.writeValue(response.getOutputStream(),result.getBody());
    }
}
