package vn.acq.simulator.contract;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.acq.simulator.auth.CurrentUserService;

@RestController
@EnableConfigurationProperties(BindingProfile.class)
public class IntegrationContractController {
    private final BindingProfile profile;
    private final ContractValidator validator;
    private final CurrentUserService users;
    public IntegrationContractController(BindingProfile profile, ContractValidator validator, CurrentUserService users) {
        this.profile = profile; this.validator = validator; this.users = users;
    }
    @GetMapping("/api/v1/admin/integration-contract")
    ContractValidator.ValidationReport status(@AuthenticationPrincipal Jwt jwt) {
        users.requireActive(jwt.getSubject());
        return validator.validateContract(profile);
    }
}
