package vn.acq.simulator.user.dto;

import vn.acq.simulator.auth.service.PasswordPolicy;

public record ResetPasswordRequest(String newPassword) {
    public ResetPasswordRequest { PasswordPolicy.validate(newPassword); }
    @Override public String toString() { return "ResetPasswordRequest[redacted]"; }
}
