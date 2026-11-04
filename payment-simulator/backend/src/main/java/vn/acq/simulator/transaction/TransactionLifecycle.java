package vn.acq.simulator.transaction;

import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import vn.acq.simulator.transaction.port.ExecutionTransport;
import vn.acq.simulator.transaction.port.BalanceResponseReader;

/** Một nơi áp dụng phản hồi cho cả đường trao đổi đồng bộ và reader lâu dài. */
@Component
public class TransactionLifecycle {
    private final ExecutionRepository repository;
    private final ExecutionJournal journal;
    private final TransactionTemplate tx;
    private final ResponseMatcher matcher;
    private final BalanceResponseReader balances;
    public TransactionLifecycle(ExecutionRepository repository,ExecutionJournal journal,TransactionTemplate tx,ResponseMatcher matcher,BalanceResponseReader balances){
        this.repository=repository;this.journal=journal;this.tx=tx;this.matcher=matcher;this.balances=balances;
    }
    public void receive(UUID version,ExecutionTransport.Incoming incoming){
        // Khóa tìm kiếm, validation và apply không được tách thành nhiều transaction.
        tx.executeWithoutResult(s->applyResponse(matcher.match(version,incoming)));
    }
    private void applyResponse(ResponseMatcher.MatchResult match){
        if(match.response()!=null){completeLocked(match.executionId(),match.response(),match.receivedAt());return;}
        UUID message=journal.inbound(match.version(),match.executionId(),match.receivedAt(),match.trace(),"INVALID".equals(match.reason())?"INVALID":"VALID");
        journal.processed(message,match.executionId(),match.reason());
        if(match.executionId()!=null){
            repository.responseEvidenceObserved(match.executionId());
            journal.event(match.executionId(),"RESPONSE_"+match.reason(),Map.of("messageId",message));
        }
    }
    public void complete(UUID id,Map<String,Object> response,Instant received){
        tx.executeWithoutResult(s->completeLocked(id,response,received));
    }
    private void completeLocked(UUID id,Map<String,Object> response,Instant received){
        var e=repository.lock(id);
        var publicResponse=publicResponse(response);
        boolean duplicate="RESPONSE_RECEIVED".equals(e.get("delivery_status"));
        boolean late=received.isAfter(((java.sql.Timestamp)e.get("response_deadline_at")).toInstant());
        UUID messageId=journal.inbound((UUID)e.get("connection_version_id"),id,received,publicResponse,"VALID");
        if(duplicate){
            boolean same=journal.firstAppliedResponse(id).filter(previous->Objects.equals(publicResponse(previous),publicResponse)).isPresent();
            if(!same)repository.review(id);else repository.responseEvidenceObserved(id);
            journal.processed(messageId,id,same?"DUPLICATE":"CONFLICT");
            journal.event(id,same?"DUPLICATE_RESPONSE":"CONFLICTING_RESPONSE",Map.of("messageId",messageId));return;
        }
        repository.applyResponse(id,response,received,late);
        if("BALANCE_INQUIRY".equals(e.get("transaction_type"))){
            var result=balances.read(response);
            for(var balance:result.observations())repository.balance(id,messageId,balance.type(),balance.currency(),balance.amountMinor(),received);
            journal.event(id,"BALANCE_DATA_EVALUATED",Map.of("status",result.status()));
        }
        repository.writeCompleted(id);
        journal.processed(messageId,id,"APPLIED");
        if(late&&e.get("timed_out_at")==null)journal.event(id,"TIMED_OUT",Map.of("reason","Phản hồi đến sau deadline"));
        journal.event(id,late?"LATE_RESPONSE_RECEIVED":"RESPONSE_RECEIVED",publicResponse);
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> publicResponse(Object value){
        var response=(Map<String,Object>)value;
        var result=new LinkedHashMap<String,Object>(response);var amounts=result.remove("additionalAmounts");
        // JSON mock giữ fingerprint để nhận ra số dư mâu thuẫn mà không ghi số dư rõ vào trace.
        if(amounts!=null&&!result.containsKey("responseDigest"))try{
            result.put("balanceDataDigest",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(amounts.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        return result;
    }
}
