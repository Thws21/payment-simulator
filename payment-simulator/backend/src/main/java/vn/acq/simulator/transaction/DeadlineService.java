package vn.acq.simulator.transaction;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Deadline ACQ độc lập với RC timeout của switch/issuer; không gửi hay đảo giao dịch. */
@Component
public class DeadlineService {
    private final ExecutionRepository repository;private final ExecutionJournal journal;private final TransactionTemplate tx;
    public DeadlineService(ExecutionRepository repository,ExecutionJournal journal,TransactionTemplate tx){this.repository=repository;this.journal=journal;this.tx=tx;}
    public Map<String,Object> expire(UUID id,Instant now){
        Objects.requireNonNull(now);
        return tx.execute(s->{expireLocked(id,now);var row=repository.lock(id);var view=new LinkedHashMap<String,Object>();
            view.put("executionId",id);view.put("deliveryStatus",row.get("delivery_status"));view.put("timedOutAt",row.get("timed_out_at"));view.put("version",row.get("version"));return Collections.unmodifiableMap(view);});
    }
    public int expireDue(Instant now){
        Objects.requireNonNull(now);
        return tx.execute(s->{int count=0;for(var row:repository.expiredRetail(now))if(expireLocked((UUID)row.get("id"),now))count++;return count;});
    }
    private boolean expireLocked(UUID id,Instant now){
        var row=repository.lock(id);var deadline=(Timestamp)row.get("response_deadline_at");
        if(!Set.of("SENDING","WAITING_RESPONSE","SENT_UNKNOWN").contains(row.get("delivery_status"))||deadline==null||now.isBefore(deadline.toInstant()))return false;
        repository.timedOut(id);
        journal.event(id,"TIMED_OUT",Map.of("reason","Hết thời gian chờ tại ACQ","timeoutSource","ACQ_LOCAL","automaticRetry",false));return true;
    }
}
