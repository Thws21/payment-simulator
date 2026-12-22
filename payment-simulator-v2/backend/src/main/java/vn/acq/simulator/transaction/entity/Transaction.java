package vn.acq.simulator.transaction.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import java.util.UUID;
import java.util.Map;
import java.util.LinkedHashMap;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Mapping lưu trữ; chỉ DTO được trả ra API. */
@Entity
@Table(name = "transactions")
@JsonIgnoreType
public class Transaction {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "transaction_type", nullable = false, length = 20)
    private String transactionType;

    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    @Column(name = "terminal_id", nullable = false)
    private UUID terminalId;

    @Column(name = "test_card_id", nullable = false)
    private UUID testCardId;

    @Column(name = "original_transaction_id")
    private UUID originalTransactionId;

    @Column(name = "amount_minor")
    private Long amountMinor;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "transaction_snapshot", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> transactionSnapshot;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "iso_context", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> isoContext = new LinkedHashMap<>();

    public Transaction() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getTransactionType() { return transactionType; }
    public void setTransactionType(String transactionType) { this.transactionType = transactionType; }

    public UUID getRequestedBy() { return requestedBy; }
    public void setRequestedBy(UUID requestedBy) { this.requestedBy = requestedBy; }

    public UUID getTerminalId() { return terminalId; }
    public void setTerminalId(UUID terminalId) { this.terminalId = terminalId; }

    public UUID getTestCardId() { return testCardId; }
    public void setTestCardId(UUID testCardId) { this.testCardId = testCardId; }

    public UUID getOriginalTransactionId() { return originalTransactionId; }
    public void setOriginalTransactionId(UUID originalTransactionId) { this.originalTransactionId = originalTransactionId; }

    public Long getAmountMinor() { return amountMinor; }
    public void setAmountMinor(Long amountMinor) { this.amountMinor = amountMinor; }

    public Map<String, Object> getTransactionSnapshot() { return transactionSnapshot; }
    public void setTransactionSnapshot(Map<String, Object> transactionSnapshot) { this.transactionSnapshot = transactionSnapshot; }

    public Map<String, Object> getIsoContext() { return isoContext; }
    public void setIsoContext(Map<String, Object> isoContext) { this.isoContext = isoContext; }
}
