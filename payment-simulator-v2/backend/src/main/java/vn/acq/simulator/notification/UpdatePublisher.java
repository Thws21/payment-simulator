package vn.acq.simulator.notification;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import vn.acq.simulator.journal.service.ExecutionJournalService;
import vn.acq.simulator.integration.napas.NapasConnectionManager;
import vn.acq.simulator.integration.napas.dto.NapasConnectionView;
@Component
public final class UpdatePublisher {
    private final AuthorizedSessionRegistry sessions;private final NotificationProjection projection;
    public UpdatePublisher(AuthorizedSessionRegistry sessions,NotificationProjection projection) {this.sessions=sessions;this.projection=projection;}
    @EventListener public void changed(ExecutionJournalService.TransactionChanged event) {transactionChanged(event.transactionId(),event.eventId());}
    @EventListener public void connection(NapasConnectionManager.ConnectionChanged event) {connectionChanged(event.data());}
    public void transactionChanged(UUID id,long eventId) {sessions.transaction(id,actor->projection.transaction(actor,id));}
    public void connectionChanged(NapasConnectionView data) {sessions.connection(data);}
}
