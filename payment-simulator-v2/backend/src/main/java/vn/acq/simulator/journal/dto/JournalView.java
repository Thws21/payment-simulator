package vn.acq.simulator.journal.dto;

import java.time.Instant;
import java.util.UUID;
import java.util.Map;
import java.util.List;
import vn.acq.simulator.common.security.UserSummary;

public record JournalView(List<TimelineEntry> timeline,List<MessageEntry> messages,List<ReviewEntry> reviews,List<AttemptEntry> sendAttempts) {
    public record TimelineEntry(String eventId,String eventType,Instant occurredAt,UserSummary actor,UUID messageId,Map<String,Object> details) {}
    public record MessageEntry(UUID messageId,String direction,String mti,String parseStatus,String parseError,Instant observedAt,Instant recordedAt,Map<String,String> fields) {}
    public record ReviewEntry(UUID reviewId,String action,String note,UserSummary reviewedBy,Instant createdAt) {}
    public record AttemptEntry(UUID attemptId,Instant startedAt,Instant finishedAt,String result,String errorCode,String errorSummary) {}
}
