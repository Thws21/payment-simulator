package vn.acq.simulator.merchant.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import java.time.Instant;
import java.util.UUID;

/** Mapping lưu trữ; chỉ DTO được trả ra API. */
@Entity
@Table(name = "merchants")
@JsonIgnoreType
public class Merchant {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "mid", nullable = false, length = 15)
    private String mid;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "mcc", nullable = false, length = 4)
    private String mcc;

    @Column(name = "location", nullable = false, length = 40)
    private String location;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public Merchant() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getMid() { return mid; }
    public void setMid(String mid) { this.mid = mid; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getMcc() { return mcc; }
    public void setMcc(String mcc) { this.mcc = mcc; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
