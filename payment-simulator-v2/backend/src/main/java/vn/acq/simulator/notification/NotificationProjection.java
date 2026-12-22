package vn.acq.simulator.notification;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.transaction.service.TransactionQueryService;
import vn.acq.simulator.notification.dto.TransactionUpdated;
@Service
public class NotificationProjection {
    private final TransactionQueryService queries;
    public NotificationProjection(TransactionQueryService queries) {this.queries=queries;}
    @Transactional(readOnly=true,propagation=Propagation.REQUIRES_NEW,isolation=Isolation.REPEATABLE_READ)
    public TransactionUpdated transaction(Actor actor,UUID id) {return TransactionUpdated.from(queries.detail(actor,id,Locale.ROOT));}
}
