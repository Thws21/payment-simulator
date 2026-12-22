package vn.acq.simulator.auth.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record LoginRequest(@NotNull @Size(max=256) String username,
        @NotNull @Pattern(regexp="[!-~]{8,128}") String password) {
    @Override public String toString() { return "LoginRequest[redacted]"; }
}
