package vn.acq.simulator.card.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import java.time.Instant;
import java.util.UUID;

/** Mapping lưu trữ; chỉ DTO được trả ra API. */
@Entity
@Table(name = "test_cards")
@JsonIgnoreType
public class TestCard {
    @Id
    @Column(name = "id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "masked_pan", nullable = false, length = 32)
    private String maskedPan;

    @Column(name = "protected_payload", nullable = false, columnDefinition = "bytea")
    private byte[] protectedPayload;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "assigned_tester_id")
    private UUID assignedTesterId;

    public UUID getAssignedTesterId() { return assignedTesterId; }
    public void setAssignedTesterId(UUID value) { assignedTesterId = value; }

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public TestCard() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getMaskedPan() { return maskedPan; }
    public void setMaskedPan(String maskedPan) { this.maskedPan = maskedPan; }

    public byte[] getProtectedPayload() { return protectedPayload; }
    public void setProtectedPayload(byte[] protectedPayload) { this.protectedPayload = protectedPayload; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
