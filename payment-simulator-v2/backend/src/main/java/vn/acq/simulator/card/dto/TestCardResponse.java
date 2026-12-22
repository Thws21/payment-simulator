package vn.acq.simulator.card.dto;

import java.time.Instant;
import java.util.UUID;

public record TestCardResponse(UUID id,String name,String maskedPan,boolean active,UUID createdBy,Instant createdAt,Instant updatedAt,
    UUID assignedTesterId,String assignedTesterUsername) {}
