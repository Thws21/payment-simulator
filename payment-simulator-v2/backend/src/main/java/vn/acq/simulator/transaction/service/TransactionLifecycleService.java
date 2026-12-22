package vn.acq.simulator.transaction.service;

import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.common.persistence.StoredJson;
import vn.acq.simulator.journal.entity.SendAttempt;
import vn.acq.simulator.journal.repository.*;
import vn.acq.simulator.journal.service.ExecutionJournalService;
import vn.acq.simulator.transaction.dto.InquiryResult;
import vn.acq.simulator.transaction.entity.*;
import vn.acq.simulator.transaction.port.ValidatedResponse;
import vn.acq.simulator.transaction.repository.TransactionRepository;

/** Điểm duy nhất thay đổi tiến độ/kết quả; khóa parent trước mọi projection/journal. */
@Service
@Transactional
public class TransactionLifecycleService {
    public record DispatchClaim(UUID transactionId,UUID dispatchToken) {
        @Override public String toString() { return "DispatchClaim[transactionId="+transactionId+",token=redacted]"; }
    }
    public enum SendCertainty { NOT_SENT,UNCERTAIN }
    public enum TransportError { NOT_CONNECTED,WRITE_FAILED,WRITE_TIMEOUT,DISCONNECTED,RECOVERY_INTERRUPTED }
    public boolean recordCash(UUID id,UUID actor,String requested) {
        var rows=lock(id);if(rows==null)throw new vn.acq.simulator.common.api.ApiException("TRANSACTION_NOT_FOUND");
        if(!actor.equals(rows.transaction().getRequestedBy()))throw new vn.acq.simulator.common.api.ApiException("CASH_RESULT_OWNER_REQUIRED");
        if(!"CASH".equals(rows.transaction().getTransactionType()))throw new vn.acq.simulator.common.api.ApiException("NOT_CASH_TRANSACTION");
        if(!java.util.Set.of("FULL_DISPENSED","NOT_DISPENSED").contains(requested))throw new vn.acq.simulator.common.api.ApiException("INVALID_REQUEST");
        String current=rows.result().getCashOutcome();
        if(!"NOT_ATTEMPTED".equals(current)) {
            if(requested.equals(current))return false;throw new vn.acq.simulator.common.api.ApiException("CASH_RESULT_CONFLICT");
        }
        boolean child=em.createQuery("select count(t) from Transaction t where t.originalTransactionId=:id",Long.class).setParameter("id",id).getSingleResult()>0;
        if(!TransactionActionRules.canConfirmCash(rows.transaction(),rows.processing(),rows.result(),actor,child))throw new vn.acq.simulator.common.api.ApiException("CASH_RESULT_NOT_ALLOWED");
        rows.result().setCashOutcome(requested);journal.append(id,"CASH_RESULT_RECORDED",actor,null,Map.of("cashOutcome",requested));return true;
    }
    public vn.acq.simulator.review.dto.ReviewResponse review(UUID id,vn.acq.simulator.common.security.UserSummary actor,vn.acq.simulator.review.dto.ReviewRequest request,Instant at) {
        var rows=lock(id);if(rows==null)throw new vn.acq.simulator.common.api.ApiException("TRANSACTION_NOT_FOUND");
        if("MARKED_REVIEWED".equals(request.action())) {
            if(!"REQUIRED".equals(rows.result().getReviewStatus()))throw new vn.acq.simulator.common.api.ApiException("TRANSACTION_REVIEW_NOT_REQUIRED");
            rows.result().setReviewStatus("REVIEWED");
        }
        var note=new vn.acq.simulator.review.entity.TransactionReview();note.setTransactionId(id);note.setReviewedBy(actor.id());note.setAction(request.action());note.setNote(request.note());note.setCreatedAt(at);em.persist(note);
        journal.append(id,request.action().equals("NOTE_ADDED")?"REVIEW_NOTE_ADDED":"TRANSACTION_REVIEWED",actor.id(),null,Map.of("reviewId",note.getId().toString(),"reviewStatus",rows.result().getReviewStatus(),"action",request.action()));
        return new vn.acq.simulator.review.dto.ReviewResponse(note.getId(),id,request.action(),request.note(),new vn.acq.simulator.review.dto.ReviewResponse.Reviewer(actor.id(),actor.displayName()),rows.result().getReviewStatus(),at);
    }
    private record Rows(Transaction transaction,TransactionProcessing processing,TransactionResult result) {}
    private final TransactionRepository transactions;
    private final SendAttemptRepository attempts;
    private final MessageRepository messages;
    private final ExecutionJournalService journal;
    private final EntityManager em;
    public TransactionLifecycleService(TransactionRepository transactions,SendAttemptRepository attempts,MessageRepository messages,ExecutionJournalService journal,EntityManager em) {
        this.transactions=transactions;this.attempts=attempts;this.messages=messages;this.journal=journal;this.em=em;
    }
    private Rows lock(UUID id) {
        var transaction=transactions.lockById(id);
        return transaction.map(t -> new Rows(t,em.find(TransactionProcessing.class,id),em.find(TransactionResult.class,id))).orElse(null);
    }
    private boolean token(Rows rows,UUID token) { return rows!=null && token!=null && token.equals(rows.processing().getDispatchToken()); }
    @Transactional(readOnly=true)
    public List<DispatchClaim> pendingDispatches(Instant lostAt) {
        return em.createQuery("select p.id,p.dispatchToken from TransactionProcessing p where p.deliveryStatus in ('SENDING','WAITING_RESPONSE') and p.dispatchToken is not null and p.sendStartedAt<=:at order by p.id",Object[].class)
            .setParameter("at",lostAt).getResultList().stream().map(row -> new DispatchClaim((UUID)row[0],(UUID)row[1])).toList();
    }
    public Optional<DispatchClaim> claim(UUID id) {
        var rows=lock(id);
        if(rows==null || !"ACCEPTED".equals(rows.processing().getDeliveryStatus()) || rows.processing().getDispatchToken()!=null
                || !"NONE".equals(rows.result().getReviewStatus())) return Optional.empty();
        UUID token=UUID.randomUUID();rows.processing().setDispatchToken(token);
        journal.append(id,"DISPATCH_CLAIMED",null,null,Map.of());
        return Optional.of(new DispatchClaim(id,token));
    }
    public boolean beginSend(UUID id,UUID token,Map<String,String> outbound,Instant startedAt) {
        return beginSend(id,token,outbound,startedAt,null);
    }
    public boolean beginSend(UUID id,UUID token,Map<String,String> outbound,Instant startedAt,vn.acq.simulator.integration.iso8583.dto.RequestContext proof) {
        Objects.requireNonNull(startedAt);var rows=lock(id);
        if(!token(rows,token) || !"ACCEPTED".equals(rows.processing().getDeliveryStatus()) || !"NONE".equals(rows.result().getReviewStatus())) return false;
        if(attempts.findByTransactionId(id).isPresent()) return false;
        if(proof!=null) {
            if(!id.equals(proof.transactionId()))throw new IllegalArgumentException("Invalid response proof");
            var saved=new LinkedHashMap<>(rows.transaction().getIsoContext());
            saved.put("responseProof",vn.acq.simulator.transaction.worker.ResponseProof.store(proof));rows.transaction().setIsoContext(saved);
        }
        var context=TransactionQueryService.context(rows.transaction());
        if(context.stan()==null || context.rrn()==null || context.responseTimeoutMs()<=0) throw new IllegalStateException("Missing prepared ISO context");
        SendAttempt attempt=new SendAttempt();attempt.setTransactionId(id);attempt.setStartedAt(startedAt);attempts.save(attempt);
        var p=rows.processing();p.setDeliveryStatus("SENDING");p.setSendStartedAt(startedAt);p.setResponseDeadlineAt(startedAt.plusMillis(context.responseTimeoutMs()));
        outcome(rows,"UNKNOWN");
        var message=journal.message(id,"OUTBOUND",context.mti(),outbound,null,startedAt,null);
        journal.append(id,"SEND_INTENT_RECORDED",null,message.getId(),Map.of("deliveryStatus","SENDING"));return true;
    }
    public boolean written(UUID id,UUID token,Instant finishedAt) {
        var rows=lock(id);if(!token(rows,token)) return false;
        var attempt=attempts.findByTransactionId(id).orElse(null);
        if(attempt==null || !"STARTED".equals(attempt.getResult())) return false;
        if(finishedAt.isBefore(attempt.getStartedAt())) throw new IllegalArgumentException("Invalid completion time");
        attempt.setResult("WRITE_COMPLETED");attempt.setFinishedAt(finishedAt);
        if("SENDING".equals(rows.processing().getDeliveryStatus())) rows.processing().setDeliveryStatus("WAITING_RESPONSE");
        journal.append(id,"WRITE_COMPLETED",null,null,Map.of("result","WRITE_COMPLETED"));return true;
    }
    public boolean sendFailed(UUID id,UUID token,SendCertainty certainty,TransportError error,Instant failedAt) {
        Objects.requireNonNull(certainty);Objects.requireNonNull(error);var rows=lock(id);
        if(!token(rows,token) || "RESPONSE_RECEIVED".equals(rows.processing().getDeliveryStatus())) return false;
        var attempt=attempts.findByTransactionId(id).orElse(null);
        if(attempt==null || Set.of("FAILED_NOT_SENT","SENT_UNKNOWN").contains(attempt.getResult())) return false;
        if(failedAt.isBefore(attempt.getStartedAt())) throw new IllegalArgumentException("Invalid completion time");
        boolean notSent=certainty==SendCertainty.NOT_SENT && "STARTED".equals(attempt.getResult());
        if("STARTED".equals(attempt.getResult())) {
            attempt.setResult(notSent?"FAILED_NOT_SENT":"SENT_UNKNOWN");attempt.setFinishedAt(failedAt);
        }
        attempt.setErrorCode(error.name());attempt.setErrorSummary("Transport error: "+error.name());
        var p=rows.processing();
        if(!"TIMED_OUT".equals(p.getDeliveryStatus())) p.setDeliveryStatus(notSent?"FAILED_NOT_SENT":"SENT_UNKNOWN");
        outcome(rows,"TIMED_OUT".equals(p.getDeliveryStatus()) || !notSent?"UNKNOWN":"NOT_EVALUATED");
        if(!notSent || "TIMED_OUT".equals(p.getDeliveryStatus())) rows.result().setReviewStatus("REQUIRED");
        journal.append(id,"SEND_FAILED",null,null,Map.of("deliveryStatus",p.getDeliveryStatus(),"errorCode",error.name()));return true;
    }
    public boolean timeout(UUID id,Instant checkedAt) {
        var rows=lock(id);if(rows==null) return false;var p=rows.processing();
        if(!Set.of("SENDING","WAITING_RESPONSE","SENT_UNKNOWN").contains(p.getDeliveryStatus()) || p.getResponseDeadlineAt()==null
                || checkedAt.isBefore(p.getResponseDeadlineAt())) return false;
        p.setDeliveryStatus("TIMED_OUT");p.setTimedOutAt(checkedAt);outcome(rows,"UNKNOWN");rows.result().setReviewStatus("REQUIRED");
        journal.append(id,"RESPONSE_TIMED_OUT",null,null,Map.of("deliveryStatus","TIMED_OUT","reviewStatus","REQUIRED"));return true;
    }
    public void recover(UUID id,Instant at) {
        var rows=lock(id);if(rows==null)return;var p=rows.processing();
        if("ACCEPTED".equals(p.getDeliveryStatus()) && attempts.findByTransactionId(id).isEmpty()) {
            if(p.getDispatchToken()!=null) {p.setDispatchToken(null);journal.append(id,"DISPATCH_RELEASED",null,null,Map.of());}return;
        }
        if(Set.of("SENDING","WAITING_RESPONSE").contains(p.getDeliveryStatus()))sendFailed(id,p.getDispatchToken(),SendCertainty.UNCERTAIN,TransportError.RECOVERY_INTERRUPTED,at);
    }
    public void preparationFailed(UUID id,UUID token) {
        var rows=lock(id);if(!token(rows,token) || !"ACCEPTED".equals(rows.processing().getDeliveryStatus()) || attempts.findByTransactionId(id).isPresent())return;
        rows.processing().setDeliveryStatus("FAILED_NOT_SENT");outcome(rows,"NOT_EVALUATED");rows.result().setReviewStatus("REQUIRED");
        journal.append(id,"PREPARATION_FAILED",null,null,Map.of("deliveryStatus","FAILED_NOT_SENT","errorCode","ISO_PREPARATION_FAILED"));
    }
    public void apply(UUID id,ValidatedResponse response,Instant receivedAt) {
        var rows=lock(id);if(rows==null) throw new IllegalArgumentException("Unmatched response");
        var context=TransactionQueryService.context(rows.transaction());
        boolean reversal="REVERSAL".equals(rows.transaction().getTransactionType());
        if(!id.equals(response.transactionId()) || !Objects.equals(context.stan(),response.stan()) || !Objects.equals(context.rrn(),response.rrn())
                || !(reversal?"0430":"0210").equals(response.mti())
                || response.safeFields().containsKey("39") && !response.responseCode().equals(response.safeFields().get("39"))
                || response.safeFields().containsKey("11") && !response.stan().equals(response.safeFields().get("11"))
                || response.safeFields().containsKey("37") && !response.rrn().equals(response.safeFields().get("37"))) throw new IllegalArgumentException("Response proof mismatch");
        if(reversal && !Set.of(ValidatedResponse.Outcome.ACKNOWLEDGED,ValidatedResponse.Outcome.REJECTED,ValidatedResponse.Outcome.UNKNOWN).contains(response.outcome())
                || !reversal && !Set.of(ValidatedResponse.Outcome.APPROVED,ValidatedResponse.Outcome.DECLINED,ValidatedResponse.Outcome.UNKNOWN).contains(response.outcome())) throw new IllegalArgumentException("Outcome does not match MTI");
        InquiryResult data=inquiry(rows.transaction().getTransactionType(),response);
        var incoming=journal.message(id,"INBOUND",response.mti(),response.safeFields(),response.fingerprint(),receivedAt,null);
        var p=rows.processing();var r=rows.result();
        if(r.getResultMessageId()!=null) {
            var primary=messages.findById(r.getResultMessageId()).orElseThrow();
            boolean duplicate=response.fingerprint().equals(primary.getFingerprint());
            if(!duplicate) r.setReviewStatus("REQUIRED");
            journal.append(id,duplicate?"RESPONSE_DUPLICATE":"RESPONSE_CONFLICT",null,incoming.getId(),Map.of("reviewStatus",r.getReviewStatus()));return;
        }
        if(Set.of("ACCEPTED","FAILED_NOT_SENT").contains(p.getDeliveryStatus())) {
            r.setReviewStatus("REQUIRED");journal.append(id,"RESPONSE_UNEXPECTED",null,incoming.getId(),Map.of("reviewStatus","REQUIRED"));return;
        }
        boolean late=p.getTimedOutAt()!=null || p.getResponseDeadlineAt()==null || !receivedAt.isBefore(p.getResponseDeadlineAt());
        p.setDeliveryStatus("RESPONSE_RECEIVED");p.setResponseReceivedAt(receivedAt);outcome(rows,response.outcome().name());
        r.setResponseCode(response.responseCode());r.setResultMessageId(incoming.getId());r.setResultData(data==null?null:StoredJson.object(data));
        if(late || response.outcome()==ValidatedResponse.Outcome.UNKNOWN || data!=null && !Set.of("VALID","EMPTY").contains(data.status())) r.setReviewStatus("REQUIRED");
        journal.append(id,"RESPONSE_APPLIED",null,incoming.getId(),Map.of("late",late,"reviewStatus",r.getReviewStatus()));
        if(late) journal.append(id,"RESPONSE_LATE",null,incoming.getId(),Map.of("late",true));
    }
    private void outcome(Rows rows,String outcome) {
        if("REVERSAL".equals(rows.transaction().getTransactionType())) rows.result().setReversalOutcome(outcome);
        else rows.result().setBusinessOutcome(outcome);
    }
    private InquiryResult inquiry(String type,ValidatedResponse response) {
        InquiryResult data=response.inquiry();
        if(!Set.of("BALANCE_INQUIRY","MINI_STATEMENT").contains(type)) {
            if(data!=null) throw new IllegalArgumentException("Unexpected inquiry data");return null;
        }
        if(response.outcome()!=ValidatedResponse.Outcome.APPROVED) return null;
        if(data==null) return "BALANCE_INQUIRY".equals(type)?new InquiryResult.Balance("NOT_AVAILABLE",null):new InquiryResult.Statement("NOT_AVAILABLE",List.of(),null);
        if("BALANCE_INQUIRY".equals(type) && !(data instanceof InquiryResult.Balance) || "MINI_STATEMENT".equals(type) && !(data instanceof InquiryResult.Statement)
            || !Set.of("VALID","NOT_AVAILABLE","INVALID","OVERFLOW","EMPTY","BLOCKED_EMPTY").contains(data.status())) throw new IllegalArgumentException("Invalid normalized inquiry");
        return data;
    }
}
