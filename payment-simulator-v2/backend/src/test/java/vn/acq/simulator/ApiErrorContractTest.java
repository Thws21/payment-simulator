package vn.acq.simulator;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import vn.acq.simulator.common.api.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;

class ApiErrorContractTest {
    MockMvc mvc;
    @BeforeEach void setup() {
        mvc=MockMvcBuilders.standaloneSetup(new SampleController())
            .setControllerAdvice(new ApiExceptionHandler(new ApiResponseFactory(new ResponseCatalog())))
            .addFilters(new RequestIdFilter()).build();
    }
    record Input(@Pattern(regexp="[!-~]{8,128}") String password) {}
    @RestController static class SampleController {
        @PostMapping("/sample") void validate(@Valid @RequestBody Input input) {}
        @GetMapping("/failure") void fail() { throw new IllegalStateException("secret-password-should-never-appear"); }
        @GetMapping("/locked") void locked() { throw new ApiException("LOGIN_FAILED","ACCOUNT_LOCKED"); }
        @GetMapping("/denied") void denied() { throw new org.springframework.security.access.AccessDeniedException("internal rule"); }
    }
    @Test void validationNeverReflectsPasswordOrRejectedValue() throws Exception {
        mvc.perform(post("/sample").contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"sensitive value\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("password"))
            .andExpect(content().string(not(containsString("sensitive value"))))
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.requestId").isNotEmpty());
    }
    @Test void malformedJsonAndInternalFailureUseSameEnvelope() throws Exception {
        mvc.perform(post("/sample").contentType(MediaType.APPLICATION_JSON).content("{bad secret"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data").value(nullValue()))
            .andExpect(content().string(not(containsString("secret"))));
        mvc.perform(get("/failure").header("Accept-Language","en"))
            .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
            .andExpect(content().string(not(containsString("secret-password"))));
    }
    @Test void loginReasonIsLocalizedWithoutChangingStableCode() throws Exception {
        mvc.perform(get("/locked").header("Accept-Language","en"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED"))
            .andExpect(jsonPath("$.reasonCode").value("ACCOUNT_LOCKED"))
            .andExpect(jsonPath("$.message").value("Account is locked. Please contact admin"));
    }
    @Test void methodSecurityDenialIs403RatherThanInternalError() throws Exception {
        mvc.perform(get("/denied")).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
}
