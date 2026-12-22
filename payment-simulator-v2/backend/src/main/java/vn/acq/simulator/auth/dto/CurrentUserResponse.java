package vn.acq.simulator.auth.dto;

import java.util.UUID;

public record CurrentUserResponse(UUID id,String username,String displayName,String role) {}
