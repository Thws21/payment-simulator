package vn.acq.simulator.user.dto;

import java.util.UUID;
import java.time.Instant;

public record TesterResponse(UUID id,String username,String displayName,String role,String status,
        UUID createdBy,Instant createdAt,Instant updatedAt,Instant deletedAt) {}
