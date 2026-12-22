package vn.acq.simulator.user.dto;

import vn.acq.simulator.auth.service.PasswordPolicy;
import vn.acq.simulator.common.api.InputRules;

public record CreateTesterRequest(String username,String displayName,String password) {
    public CreateTesterRequest {
        InputRules.matches(username,"[A-Za-z0-9._-]{3,50}");
        displayName=InputRules.requiredText(displayName,100); PasswordPolicy.validate(password);
    }
    @Override public String toString() { return "CreateTesterRequest[redacted]"; }
}
