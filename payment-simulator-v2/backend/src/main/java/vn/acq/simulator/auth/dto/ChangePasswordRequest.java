package vn.acq.simulator.auth.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ChangePasswordRequest(
    @NotNull @Pattern(regexp="[!-~]{8,128}") String currentPassword,
    @NotNull @Pattern(regexp="[!-~]{8,128}") String newPassword) {
    @Override public String toString() { return "ChangePasswordRequest[REDACTED]"; }
}
