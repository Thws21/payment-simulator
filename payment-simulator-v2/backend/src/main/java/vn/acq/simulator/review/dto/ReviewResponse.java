package vn.acq.simulator.review.dto;
import java.time.Instant;
import java.util.UUID;
public record ReviewResponse(UUID reviewId,UUID transactionId,String action,String note,Reviewer reviewedBy,String reviewStatus,Instant createdAt) {
    public record Reviewer(UUID id,String displayName) {}
}
