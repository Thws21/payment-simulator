package vn.acq.simulator.terminal.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import java.time.Instant;
import java.util.UUID;

/** Mapping lưu trữ; chỉ DTO được trả ra API. */
@Entity
@Table(name = "terminals")
@JsonIgnoreType
public class Terminal {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "terminal_type", nullable = false, length = 3)
    private String terminalType;

    @Column(name = "tid", nullable = false, length = 8)
    private String tid;

    @Column(name = "merchant_id")
    private UUID merchantId;

    @Column(name = "operator_name", length = 200)
    private String operatorName;

    @Column(name = "acceptor_id", length = 15)
    private String acceptorId;

    @Column(name = "mcc", length = 4)
    private String mcc;

    @Column(name = "location", nullable = false, length = 40)
    private String location;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public Terminal() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getTerminalType() { return terminalType; }
    public void setTerminalType(String terminalType) { this.terminalType = terminalType; }

    public String getTid() { return tid; }
    public void setTid(String tid) { this.tid = tid; }

    public UUID getMerchantId() { return merchantId; }
    public void setMerchantId(UUID merchantId) { this.merchantId = merchantId; }

    public String getOperatorName() { return operatorName; }
    public void setOperatorName(String operatorName) { this.operatorName = operatorName; }

    public String getAcceptorId() { return acceptorId; }
    public void setAcceptorId(String acceptorId) { this.acceptorId = acceptorId; }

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
