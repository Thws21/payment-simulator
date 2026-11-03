package vn.acq.simulator.contract;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import vn.acq.simulator.auth.CurrentUserService;
import vn.acq.simulator.common.config.SecurityConfig;
import vn.acq.simulator.common.exception.ApiException;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(value = IntegrationContractController.class, properties = {
        "acq.jwt-secret=contract-test-secret-at-least-32-bytes", "acq.integration-contract.enabled=false"})
@Import({SecurityConfig.class, ContractValidator.class})
class IntegrationContractControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean CurrentUserService users;
    @Test void anonymousCannotReadIntegrationStatus() throws Exception {
        mvc.perform(get("/api/v1/admin/integration-contract")).andExpect(status().isUnauthorized());
        verifyNoInteractions(users);
    }
    @Test void nonAdminCannotReadIntegrationStatus() throws Exception {
        mvc.perform(get("/api/v1/admin/integration-contract").with(jwt()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(users);
    }
    @Test void activeAdminSeesBlockedReportWithoutConfigValues() throws Exception {
        mvc.perform(get("/api/v1/admin/integration-contract").with(jwt()
                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.readiness").value("BLOCKED"))
                .andExpect(jsonPath("$.issues[?(@.path == 'enabled')].code").value("DISABLED"))
                .andExpect(jsonPath("$.acqNapas").doesNotExist())
                .andExpect(jsonPath("$.approvalRef").doesNotExist());
        verify(users).requireActive("user");
    }
    @Test void disabledAdminCannotReadIntegrationStatus() throws Exception {
        when(users.requireActive("user")).thenThrow(new ApiException(401, "USER_DISABLED", "Tài khoản không còn hoạt động"));
        mvc.perform(get("/api/v1/admin/integration-contract").with(jwt()
                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isUnauthorized());
    }
}
