package vn.acq.simulator.transaction.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import java.util.UUID;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Mapping lưu trữ; chỉ DTO được trả ra API. */
@Entity
@Table(name = "transaction_results")
@JsonIgnoreType
public class TransactionResult {
    @Id
    @Column(name = "transaction_id", nullable = false)
    private UUID id;

    @Column(name = "business_outcome", length = 20)
    private String businessOutcome;

    @Column(name = "cash_outcome", length = 20)
    private String cashOutcome;

    @Column(name = "reversal_outcome", length = 20)
    private String reversalOutcome;

    @Column(name = "response_code", length = 2)
    private String responseCode;

    @Column(name = "result_message_id")
    private UUID resultMessageId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_data", columnDefinition = "jsonb")
    private Map<String, Object> resultData;

    @Column(name = "review_status", nullable = false, length = 10)
    private String reviewStatus = "NONE";

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false)
    private Transaction transaction;

    public TransactionResult() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getBusinessOutcome() { return businessOutcome; }
    public void setBusinessOutcome(String businessOutcome) { this.businessOutcome = businessOutcome; }

    public String getCashOutcome() { return cashOutcome; }
    public void setCashOutcome(String cashOutcome) { this.cashOutcome = cashOutcome; }

    public String getReversalOutcome() { return reversalOutcome; }
    public void setReversalOutcome(String reversalOutcome) { this.reversalOutcome = reversalOutcome; }

    public String getResponseCode() { return responseCode; }
    public void setResponseCode(String responseCode) { this.responseCode = responseCode; }

    public UUID getResultMessageId() { return resultMessageId; }
    public void setResultMessageId(UUID resultMessageId) { this.resultMessageId = resultMessageId; }

    public Map<String, Object> getResultData() { return resultData; }
    public void setResultData(Map<String, Object> resultData) { this.resultData = resultData; }

    public String getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(String reviewStatus) { this.reviewStatus = reviewStatus; }

    public Transaction getTransaction() { return transaction; }
    public void setTransaction(Transaction transaction) { this.transaction = transaction; }
}
