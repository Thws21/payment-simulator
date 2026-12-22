package vn.acq.simulator.integration.napas.control;

import java.time.Clock;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.integration.napas.ControlAuditSink;
import vn.acq.simulator.integration.napas.dto.ControlActor;
import vn.acq.simulator.journal.entity.Event;
import vn.acq.simulator.journal.repository.EventRepository;

@Service
public class NapasControlAudit implements ControlAuditSink {
    private final EventRepository events;
    private final Clock clock;
    public NapasControlAudit(EventRepository events,Clock clock) { this.events=events;this.clock=clock; }
    @Override @Transactional
    public void record(ControlActor actor,String action,String outcome) {
        Event event=new Event();event.setActorId(actor.userId());event.setEventType("NAPAS_CONNECTION_CONTROL");
        event.setOccurredAt(clock.instant());event.setDetails(Map.of("source",actor.source().name(),"action",action,"outcome",outcome));events.save(event);
    }
}
