package vn.acq.simulator.journal.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import java.time.Instant;
import java.util.UUID;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Mapping lưu trữ; chỉ DTO được trả ra API. */
@Entity
@Table(name = "messages")
@JsonIgnoreType
public class Message {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "direction", nullable = false, length = 10)
    private String direction;

    @Column(name = "mti", length = 4)
    private String mti;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "safe_fields", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> safeFields;

    @Column(name = "parse_status", nullable = false, length = 10)
    private String parseStatus;

    @Column(name = "parse_error", columnDefinition = "text")
    private String parseError;

    @Column(name = "fingerprint", length = 64)
    private String fingerprint;

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt = Instant.now();

    public Message() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getTransactionId() { return transactionId; }
    public void setTransactionId(UUID transactionId) { this.transactionId = transactionId; }

    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }

    public String getMti() { return mti; }
    public void setMti(String mti) { this.mti = mti; }

    public Map<String, Object> getSafeFields() { return safeFields; }
    public void setSafeFields(Map<String, Object> safeFields) { this.safeFields = safeFields; }

    public String getParseStatus() { return parseStatus; }
    public void setParseStatus(String parseStatus) { this.parseStatus = parseStatus; }

    public String getParseError() { return parseError; }
    public void setParseError(String parseError) { this.parseError = parseError; }

    public String getFingerprint() { return fingerprint; }
    public void setFingerprint(String fingerprint) { this.fingerprint = fingerprint; }

    public Instant getObservedAt() { return observedAt; }
    public void setObservedAt(Instant observedAt) { this.observedAt = observedAt; }

    public Instant getRecordedAt() { return recordedAt; }
    public void setRecordedAt(Instant recordedAt) { this.recordedAt = recordedAt; }
}
