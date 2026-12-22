package vn.acq.simulator.transaction.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnoreType;
import java.time.Instant;
import java.util.UUID;

/** Mapping lưu trữ; chỉ DTO được trả ra API. */
@Entity
@Table(name = "transaction_processing")
@JsonIgnoreType
public class TransactionProcessing {
    @Id
    @Column(name = "transaction_id", nullable = false)
    private UUID id;

    @Column(name = "delivery_status", nullable = false, length = 30)
    private String deliveryStatus = "ACCEPTED";

    @Column(name = "dispatch_token")
    private UUID dispatchToken;

    @Column(name = "accepted_at", nullable = false)
    private Instant acceptedAt = Instant.now();

    @Column(name = "send_started_at")
    private Instant sendStartedAt;

    @Column(name = "response_deadline_at")
    private Instant responseDeadlineAt;

    @Column(name = "timed_out_at")
    private Instant timedOutAt;

    @Column(name = "response_received_at")
    private Instant responseReceivedAt;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false)
    private Transaction transaction;

    public TransactionProcessing() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getDeliveryStatus() { return deliveryStatus; }
    public void setDeliveryStatus(String deliveryStatus) { this.deliveryStatus = deliveryStatus; }

    public UUID getDispatchToken() { return dispatchToken; }
    public void setDispatchToken(UUID dispatchToken) { this.dispatchToken = dispatchToken; }

    public Instant getAcceptedAt() { return acceptedAt; }
    public void setAcceptedAt(Instant acceptedAt) { this.acceptedAt = acceptedAt; }

    public Instant getSendStartedAt() { return sendStartedAt; }
    public void setSendStartedAt(Instant sendStartedAt) { this.sendStartedAt = sendStartedAt; }

    public Instant getResponseDeadlineAt() { return responseDeadlineAt; }
    public void setResponseDeadlineAt(Instant responseDeadlineAt) { this.responseDeadlineAt = responseDeadlineAt; }

    public Instant getTimedOutAt() { return timedOutAt; }
    public void setTimedOutAt(Instant timedOutAt) { this.timedOutAt = timedOutAt; }

    public Instant getResponseReceivedAt() { return responseReceivedAt; }
    public void setResponseReceivedAt(Instant responseReceivedAt) { this.responseReceivedAt = responseReceivedAt; }

    public Transaction getTransaction() { return transaction; }
    public void setTransaction(Transaction transaction) { this.transaction = transaction; }
}
