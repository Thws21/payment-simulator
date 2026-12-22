package vn.acq.simulator.journal.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.journal.entity.Event;
import vn.acq.simulator.journal.repository.EventRepository;

@Service
public class AuditJournal {
    private final EventRepository events;
    private final Clock clock;
    public AuditJournal(EventRepository events,Clock clock) { this.events=events;this.clock=clock; }
    @Transactional(propagation=Propagation.MANDATORY)
    public void catalogChange(Actor actor,String type,UUID id,String action,List<String> changedFields) {
        String key=switch(type) { case "TESTER" -> "userId"; case "MERCHANT" -> "merchantId";
            case "TERMINAL" -> "terminalId"; case "TEST_CARD" -> "cardId"; default -> throw new IllegalArgumentException("Unknown audit type"); };
        Event event=new Event();event.setActorId(actor.id());event.setEventType(type+"_"+action);
        event.setDetails(Map.of(key,id.toString(),"changedFields",List.copyOf(changedFields)));
        event.setOccurredAt(clock.instant()); events.save(event);
    }
}
