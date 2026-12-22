package vn.acq.simulator;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import vn.acq.simulator.auth.controller.SessionAuthController;
import vn.acq.simulator.auth.service.*;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.config.*;
import vn.acq.simulator.user.entity.User;
import vn.acq.simulator.user.repository.UserRepository;
import vn.acq.simulator.user.service.UserAccessService;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;

@WebMvcTest(SessionAuthController.class)
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Import({SessionSecurityConfiguration.class,PasswordConfiguration.class,SessionAuthenticationService.class,
    ActiveSessionGuard.class,UserAccessService.class,SessionTracker.class,SessionCookies.class,
    ApiResponseFactory.class,ResponseCatalog.class})
class SessionAuthTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder encoder;
    @Autowired SessionTracker sessions;
    @MockitoBean UserRepository users;
    @MockitoBean AdminPasswordService adminPasswords;
    @MockitoBean Clock clock;
    User user;
    Instant now=Instant.parse("2026-12-10T00:00:00Z");
    record Browser(MockHttpSession session,String token) {}

    @BeforeEach void setup() {
        when(clock.instant()).thenReturn(now); when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        user=new User(); user.setId(UUID.randomUUID()); user.setUsername("Tester");
        user.setDisplayName("Tester");user.setRole("TESTER");user.setPasswordHash(encoder.encode("password123"));
        when(users.findByUsername("Tester")).thenReturn(Optional.of(user));
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
    }
    Browser anonymous() throws Exception {
        var result=mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
        return new Browser((MockHttpSession)result.getRequest().getSession(false),json.readTree(result.getResponse().getContentAsString()).at("/data/token").asText());
    }
    Browser login() throws Exception {
        Browser browser=anonymous(); String before=browser.session().getId();
        mvc.perform(post("/api/v1/auth/login").session(browser.session()).header("X-CSRF-TOKEN",browser.token())
            .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\" Tester \",\"password\":\"password123\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.user.username").value("Tester"))
            .andExpect(content().string(not(containsString("authVersion"))))
            .andExpect(header().string("Set-Cookie",allOf(containsString("HttpOnly"),containsString("Max-Age=2592000"),containsString("SameSite=Lax"))));
        assertNotEquals(before,browser.session().getId());
        mvc.perform(post("/api/v1/auth/logout").session(browser.session()).header("X-CSRF-TOKEN",browser.token()))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        var csrf=mvc.perform(get("/api/v1/auth/csrf").session(browser.session())).andReturn();
        String token=json.readTree(csrf.getResponse().getContentAsString()).at("/data/token").asText();
        assertNotEquals(browser.token(),token);
        return new Browser(browser.session(),token);
    }
    @Test void anonymousAndCsrfFailuresUseJsonEnvelope() throws Exception {
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }
    @Test void logoutOneBrowserKeepsOtherBrowserActive() throws Exception {
        Browser first=login(), second=login();
        mvc.perform(post("/api/v1/auth/logout").session(first.session()).header("X-CSRF-TOKEN",first.token()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("LOGOUT_SUCCESS"));
        assertTrue(first.session().isInvalid());
        mvc.perform(get("/api/v1/auth/me").session(second.session())).andExpect(status().isOk());
        assertEquals(1L,user.getAuthVersion());
    }
    @Test void usernameIsCaseSensitiveAndLockedReasonRequiresCorrectPassword() throws Exception {
        user.setStatus("LOCKED");
        for(String[] attempt:new String[][]{{"tester","password123","INVALID_CREDENTIALS"},{"Tester","wrongpass","INVALID_CREDENTIALS"},{"Tester","password123","ACCOUNT_LOCKED"}}) {
            Browser browser=anonymous();
            mvc.perform(post("/api/v1/auth/login").session(browser.session()).header("X-CSRF-TOKEN",browser.token())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("username",attempt[0],"password",attempt[1]))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED"))
                .andExpect(jsonPath("$.reasonCode").value(attempt[2]));
        }
    }
    @Test void authVersionChangeRevokesExistingBrowsersEvenAfterUnlock() throws Exception {
        Browser first=login(), second=login();
        user.setAuthVersion(2L);
        mvc.perform(get("/api/v1/auth/me").session(first.session())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/me").session(second.session())).andExpect(status().isUnauthorized());
        assertTrue(first.session().isInvalid()); assertTrue(second.session().isInvalid());
    }
    @Test void idleExpiresAt30DaysAndValidActivitySlidesCookie() throws Exception {
        Browser browser=login();
        when(clock.instant()).thenReturn(now.plus(java.time.Duration.ofDays(29)));
        mvc.perform(get("/api/v1/auth/me").session(browser.session())).andExpect(status().isOk())
            .andExpect(header().string("Set-Cookie",containsString("Max-Age=2592000")));
        when(clock.instant()).thenReturn(now.plus(java.time.Duration.ofDays(59)));
        mvc.perform(get("/api/v1/auth/me").session(browser.session())).andExpect(status().isUnauthorized());
    }
    @Test void trackerInvalidatesAllUserSessionsImmediately() throws Exception {
        Browser first=login(), second=login();
        sessions.invalidateUser(user.getId());
        assertTrue(first.session().isInvalid()); assertTrue(second.session().isInvalid());
    }
    @Test void lockedAndDeletedAccountsCannotKeepAuthenticatedSession() throws Exception {
        Browser browser=login();
        user.setStatus("LOCKED");
        mvc.perform(get("/api/v1/auth/me").session(browser.session())).andExpect(status().isUnauthorized());
        user.setStatus("DELETED");
        Browser anonymous=anonymous();
        mvc.perform(post("/api/v1/auth/login").session(anonymous.session()).header("X-CSRF-TOKEN",anonymous.token())
            .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"Tester\",\"password\":\"password123\"}"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.reasonCode").value("ACCOUNT_DELETED"));
    }
    @Test void secureCookieConfigurationIsHonored() {
        var response=new org.springframework.mock.web.MockHttpServletResponse();
        new SessionCookies(true,"ACQV2SESSION").refresh(response,"synthetic-session");
        assertTrue(response.getHeader("Set-Cookie").contains("Secure"));
    }
}
