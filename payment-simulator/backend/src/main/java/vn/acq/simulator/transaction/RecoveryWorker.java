package vn.acq.simulator.transaction;

import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Khôi phục một tiến trình ACQ đang active; chỉ trả quyền chuẩn bị nếu chắc chắn chưa attempt. */
@Component
public class RecoveryWorker {
    private final ExecutionRepository repository;private final ExecutionJournal journal;private final TransactionTemplate tx;private final DeadlineService deadlines;
    public RecoveryWorker(ExecutionRepository repository,ExecutionJournal journal,TransactionTemplate tx,DeadlineService deadlines){this.repository=repository;this.journal=journal;this.tx=tx;this.deadlines=deadlines;}
    public record RecoveryReport(int interrupted,int releasedPreparations,int expired){}
    public RecoveryReport recoverPending(Instant now){
        Objects.requireNonNull(now);
        return tx.execute(s->{
            int interrupted=0,released=0;
            for(var row:repository.interrupted()){
                UUID id=(UUID)row.get("id");repository.uncertain(id);repository.releaseDispatch(id);interrupted++;
                journal.event(id,"RECOVERY_SENT_UNKNOWN",Map.of("automaticRetry",false,"reason","Không phát lại khi khởi động lại"));
            }
            for(var row:repository.unattemptedClaims()){
                UUID id=(UUID)row.get("id");repository.releaseDispatch(id);released++;
                // Timeline mới phải làm polling nhận revision mới dù trạng thái vẫn ACCEPTED.
                repository.responseEvidenceObserved(id);
                journal.event(id,"RECOVERY_PREPARATION_RELEASED",Map.of("sendAttemptExists",false));
            }
            return new RecoveryReport(interrupted,released,deadlines.expireDue(now));
        });
    }
}
