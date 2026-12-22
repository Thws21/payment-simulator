package vn.acq.simulator.journal.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import vn.acq.simulator.common.security.UserSummary;
import vn.acq.simulator.journal.dto.JournalView;
import vn.acq.simulator.journal.dto.JournalView.*;
import vn.acq.simulator.journal.repository.*;
import vn.acq.simulator.review.repository.TransactionReviewRepository;
import vn.acq.simulator.user.repository.UserRepository;

@Service
@Transactional(propagation=Propagation.MANDATORY,readOnly=true)
public class JournalQueryService {
    private final EventRepository events;
    private final MessageRepository messages;
    private final TransactionReviewRepository reviews;
    private final SendAttemptRepository attempts;
    private final UserRepository users;
    public JournalQueryService(EventRepository events,MessageRepository messages,TransactionReviewRepository reviews,SendAttemptRepository attempts,UserRepository users) {
        this.events=events;this.messages=messages;this.reviews=reviews;this.attempts=attempts;this.users=users;
    }
    public JournalView load(UUID id) {
        var actors=new HashMap<UUID,UserSummary>();
        var timeline=events.findByTransactionIdOrderByIdAsc(id).stream().map(e -> new TimelineEntry(e.getId().toString(),e.getEventType(),e.getOccurredAt(),actor(e.getActorId(),actors),e.getMessageId(),SafeIsoFields.eventDetails(e.getDetails()))).toList();
        var trace=messages.findByTransactionIdOrderByRecordedAtAscIdAsc(id).stream().map(m -> new MessageEntry(m.getId(),m.getDirection(),m.getMti(),m.getParseStatus(),safeParseError(m.getParseError()),m.getObservedAt(),m.getRecordedAt(),SafeIsoFields.redact(m.getSafeFields()))).toList();
        var notes=reviews.findByTransactionIdOrderByCreatedAtAscIdAsc(id).stream().map(r -> new ReviewEntry(r.getId(),r.getAction(),r.getNote(),actor(r.getReviewedBy(),actors),r.getCreatedAt())).toList();
        var sends=attempts.findByTransactionIdOrderByStartedAtAsc(id).stream().map(a -> new AttemptEntry(a.getId(),a.getStartedAt(),a.getFinishedAt(),a.getResult(),a.getErrorCode(),a.getErrorCode()==null?null:"Transport error: "+a.getErrorCode())).toList();
        return new JournalView(timeline,trace,notes,sends);
    }
    private String safeParseError(String error) {
        if(error==null) return null;
        try { return ExecutionJournalService.ParseFailure.valueOf(error).name(); }
        catch(IllegalArgumentException ignored) { return "INVALID_MESSAGE"; }
    }
    private UserSummary actor(UUID id,Map<UUID,UserSummary> cache) {
        if(id==null) return null;
        return cache.computeIfAbsent(id,key -> users.findById(key).map(u -> new UserSummary(key,u.getUsername(),u.getDisplayName())).orElse(null));
    }
}
