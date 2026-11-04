package vn.acq.simulator.transaction;

import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.transaction.port.ExecutionTransport;

/** Đối chiếu dưới khóa execution bền vững; không dùng thứ tự hay generation socket làm khóa. */
@Component
public class ResponseMatcher {
    private final ExecutionRepository repository;
    private final ExecutionJournal journal;
    public ResponseMatcher(ExecutionRepository repository,ExecutionJournal journal){this.repository=repository;this.journal=journal;}
    // Chỉ lifecycle trong cùng transaction được tiêu thụ kết quả có khóa này.
    record MatchResult(UUID version,UUID executionId,Instant receivedAt,Map<String,Object> trace,Map<String,Object> response,String reason){
        @Override public String toString(){return "MatchResult[REDACTED]";}
    }
    @Transactional(propagation=Propagation.MANDATORY)
    MatchResult match(UUID version,ExecutionTransport.Incoming incoming){
        var rows=repository.correlation(version,incoming.correlationKey());
        UUID id=rows.size()==1?(UUID)rows.getFirst().get("id"):null;
        String reason=incoming.correlationKey()==null?"INVALID":"UNMATCHED";
        Map<String,Object> response=null;
        if(id!=null){
            var execution=rows.getFirst();
            if(!Set.of("ACCEPTED","FAILED_NOT_SENT").contains(execution.get("delivery_status"))){
                try{response=incoming.validate(object(execution.get("correlation_data")));}
                catch(Exception error){reason="INVALID";}
            }
        }
        return new MatchResult(version,id,incoming.receivedAt(),incoming.trace(),response,reason);
    }
    @SuppressWarnings("unchecked") private Map<String,Object> object(Object value){return (Map<String,Object>)journal.decode(value);}
}
