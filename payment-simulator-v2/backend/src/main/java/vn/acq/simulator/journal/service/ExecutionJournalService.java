package vn.acq.simulator.journal.service;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;
import vn.acq.simulator.journal.entity.Event;
import vn.acq.simulator.journal.entity.Message;
import vn.acq.simulator.journal.repository.*;

@Service
@Transactional(propagation=Propagation.MANDATORY)
public class ExecutionJournalService {
    public record TransactionChanged(UUID transactionId,long eventId) {}
    public enum ParseFailure { INVALID_FRAME,INVALID_FIELDS,UNMATCHED,INVALID_CORRELATION }
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ExecutionJournalService.class);
    private final EventRepository events;
    private final MessageRepository messages;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;
    public ExecutionJournalService(EventRepository events,MessageRepository messages,ApplicationEventPublisher publisher,Clock clock) {
        this.events=events;this.messages=messages;this.publisher=publisher;this.clock=clock;
    }
    public long append(UUID transactionId,String type,UUID actorId,UUID messageId,Map<String,?> details) {
        Event event=new Event();event.setTransactionId(transactionId);event.setActorId(actorId);event.setMessageId(messageId);
        event.setEventType(type);event.setDetails(SafeIsoFields.eventDetails(details));event.setOccurredAt(clock.instant());events.save(event);
        var change=new TransactionChanged(transactionId,event.getId());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try { publisher.publishEvent(change); }
                catch(RuntimeException error) { LOG.warn("Post-commit notification failed transactionId={} type={}",transactionId,error.getClass().getSimpleName()); }
            }
        });
        return event.getId();
    }
    public Message message(UUID transactionId,String direction,String mti,Map<String,String> fields,String fingerprint,Instant observedAt,ParseFailure error) {
        Message message=new Message();message.setTransactionId(transactionId);message.setDirection(direction);message.setMti(mti);
        message.setSafeFields(new LinkedHashMap<>(SafeIsoFields.redact(fields)));message.setFingerprint("INBOUND".equals(direction)?fingerprint:null);
        message.setParseStatus(error==null?"VALID":"INVALID");message.setParseError(error==null?null:error.name());
        message.setObservedAt(observedAt);message.setRecordedAt(clock.instant());return messages.save(message);
    }
}
