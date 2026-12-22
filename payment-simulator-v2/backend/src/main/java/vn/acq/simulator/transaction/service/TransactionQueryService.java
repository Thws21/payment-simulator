package vn.acq.simulator.transaction.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.persistence.StoredJson;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.journal.service.JournalQueryService;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.entity.*;
import vn.acq.simulator.user.service.UserAccessService;

@Service
public class TransactionQueryService {
    private static final String FROM=" from Transaction t, TransactionProcessing p, TransactionResult r where p.id=t.id and r.id=t.id";
    private static final Set<String> TYPES=Set.of("RETAIL","CASH","BALANCE_INQUIRY","MINI_STATEMENT","REVERSAL");
    private static final Set<String> DELIVERY=Set.of("ACCEPTED","SENDING","WAITING_RESPONSE","FAILED_NOT_SENT","SENT_UNKNOWN","TIMED_OUT","RESPONSE_RECEIVED");
    private final EntityManager em;
    private final UserAccessService users;
    private final JournalQueryService journal;
    private final ResponseCatalog catalog;
    private final ReversalEligibilityService eligibility;
    public TransactionQueryService(EntityManager em,UserAccessService users,JournalQueryService journal,ResponseCatalog catalog,ReversalEligibilityService eligibility) {
        this.em=em;this.users=users;this.journal=journal;this.catalog=catalog;this.eligibility=eligibility;
    }
    private record Rows(Transaction transaction,TransactionProcessing processing,TransactionResult result) {}
    private Rows rows(Actor actor,UUID id) {
        boolean admin=users.requireActive(actor.id()).isAdmin();
        var query=em.createQuery("select t,p,r"+FROM+" and t.id=:id"+(admin?"":" and t.requestedBy=:actor"),Object[].class).setParameter("id",id);
        if(!admin) query.setParameter("actor",actor.id());
        var row=query.getResultStream().findFirst().orElseThrow(() -> new ApiException("TRANSACTION_NOT_FOUND"));
        return new Rows((Transaction)row[0],(TransactionProcessing)row[1],(TransactionResult)row[2]);
    }
    @Transactional(readOnly=true)
    public TransactionReceipt receipt(Actor actor,UUID id) {
        var rows=rows(actor,id);var t=rows.transaction();var p=rows.processing();var r=rows.result();
        return new TransactionReceipt(id,t.getTransactionType(),amount(t),p.getDeliveryStatus(),r.getBusinessOutcome(),r.getCashOutcome(),r.getReversalOutcome(),r.getReviewStatus(),p.getAcceptedAt());
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PageResponse<TransactionSummary> list(Actor actor,TransactionFilter filter) {
        return list(actor,filter,null);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PageResponse<TransactionSummary> list(Actor actor,TransactionFilter filter,String terminalType) {
        if(terminalType!=null && !Set.of("POS","ATM").contains(terminalType)) throw new ApiException("INVALID_REQUEST");
        boolean admin=users.requireActive(actor.id()).isAdmin();InputRules.page(filter.page(),filter.size(),"id");
        long offset=(long)filter.page()*filter.size();if(offset>Integer.MAX_VALUE) throw new ApiException("INVALID_REQUEST");
        if(filter.transactionType()!=null && !TYPES.contains(filter.transactionType()) || filter.deliveryStatus()!=null && !DELIVERY.contains(filter.deliveryStatus())
                || filter.from()!=null && filter.to()!=null && !filter.from().isBefore(filter.to())) throw new ApiException("INVALID_REQUEST");
        var where=new StringBuilder(FROM);var parameters=new LinkedHashMap<String,Object>();
        if(terminalType!=null) {
            where.append(" and t.terminalId in (select terminal.id from Terminal terminal where terminal.terminalType=:terminalType)");
            parameters.put("terminalType",terminalType);
        }
        if(!admin) { where.append(" and t.requestedBy=:actor");parameters.put("actor",actor.id()); }
        condition(where,parameters,"t.transactionType","type",filter.transactionType());condition(where,parameters,"t.terminalId","terminal",filter.terminalId());
        condition(where,parameters,"p.deliveryStatus","delivery",filter.deliveryStatus());
        if(filter.from()!=null) { where.append(" and p.acceptedAt>=:from");parameters.put("from",filter.from()); }
        if(filter.to()!=null) { where.append(" and p.acceptedAt<:to");parameters.put("to",filter.to()); }
        String keyword=filter.keyword()==null?"":filter.keyword().trim();
        if(!keyword.isEmpty()) {
            if(keyword.matches("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")) condition(where,parameters,"t.id","keyword",UUID.fromString(keyword));
            else if(keyword.matches("[0-9]{6}|[0-9]{12}")) {
                where.append(" and function('jsonb_extract_path_text',t.isoContext,'").append(keyword.length()==6?"stan":"rrn").append("')=:keyword");parameters.put("keyword",keyword);
            } else throw new ApiException("INVALID_REQUEST");
        }
        var count=bind(em.createQuery("select count(t.id)"+where,Long.class),parameters).getSingleResult();
        var rows=bind(em.createQuery("select t,p,r"+where+" order by p.acceptedAt desc,t.id desc",Object[].class),parameters)
            .setFirstResult((int)offset).setMaxResults(filter.size()).getResultList();
        var items=rows.stream().map(row -> summary((Transaction)row[0],(TransactionProcessing)row[1],(TransactionResult)row[2])).toList();
        return new PageResponse<>(items,filter.page(),filter.size(),count,(int)Math.min(Integer.MAX_VALUE,(count+filter.size()-1)/filter.size()));
    }
    private static void condition(StringBuilder where,Map<String,Object> values,String column,String parameter,Object value) {
        if(value!=null) { where.append(" and ").append(column).append("=:").append(parameter);values.put(parameter,value); }
    }
    private static <T> TypedQuery<T> bind(TypedQuery<T> query,Map<String,Object> values) { values.forEach(query::setParameter);return query; }
    private TransactionSummary summary(Transaction t,TransactionProcessing p,TransactionResult r) {
        var snapshot=StoredJson.read(t.getTransactionSnapshot(),TransactionSnapshot.class);var terminal=snapshot.terminal();
        return new TransactionSummary(t.getId(),t.getTransactionType(),snapshot.requestedBy(),new TransactionSummary.Terminal(terminal.terminalId(),terminal.name(),terminal.terminalType(),terminal.tid()),
            snapshot.card().maskedPan(),amount(t),p.getDeliveryStatus(),r.getBusinessOutcome(),r.getCashOutcome(),r.getReversalOutcome(),r.getReviewStatus(),r.getResponseCode(),p.getAcceptedAt());
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public TransactionView detail(Actor actor,UUID id,Locale locale) {
        var rows=rows(actor,id);var t=rows.transaction();var p=rows.processing();var r=rows.result();var basic=summary(t,p,r);
        var snapshot=StoredJson.read(t.getTransactionSnapshot(),TransactionSnapshot.class);var trace=journal.load(id);
        var children=em.createQuery("select t.id from Transaction t where t.originalTransactionId=:id",UUID.class).setParameter("id",id).getResultList();
        UUID reversal=children.isEmpty()?null:children.getFirst();
        boolean admin=users.requireActive(actor.id()).isAdmin();
        boolean cash=TransactionActionRules.canConfirmCash(t,p,r,actor.id(),reversal!=null);
        var decision=eligibility.evaluate(t,p,r,reversal!=null);
        var card=em.find(vn.acq.simulator.card.entity.TestCard.class,t.getTestCardId());
        boolean mayUseCard=admin?card.getAssignedTesterId()==null:actor.id().equals(card.getAssignedTesterId());
        if(decision.allowed() && !mayUseCard) decision=new ReversalEligibilityService.Decision(false,"TEST_CARD_NOT_ASSIGNED",null);
        InquiryResult data=null;
        if(r.getResultData()!=null) data="MINI_STATEMENT".equals(t.getTransactionType())
            ?StoredJson.read(r.getResultData(),InquiryResult.Statement.class):StoredJson.read(r.getResultData(),InquiryResult.Balance.class);
        return new TransactionView(id,t.getTransactionType(),basic.requestedBy(),basic.terminal(),snapshot.card(),basic.maskedPan(),amount(t),t.getOriginalTransactionId(),reversal,
            snapshot,context(t),p.getDeliveryStatus(),r.getBusinessOutcome(),r.getCashOutcome(),r.getReversalOutcome(),r.getResponseCode(),r.getResultMessageId(),data,r.getReviewStatus(),
            p.getAcceptedAt(),p.getSendStartedAt(),p.getResponseDeadlineAt(),p.getTimedOutAt(),p.getResponseReceivedAt(),
            new TransactionView.Actions(cash,decision.allowed(),admin,admin && "REQUIRED".equals(r.getReviewStatus())),
            new TransactionView.ReversalEligibility(decision.allowed(),decision.reasonCode()==null?decision.code():decision.reasonCode(),catalog.message(decision.code(),decision.reasonCode(),locale)),
            trace.timeline().isEmpty()?"0":trace.timeline().getLast().eventId(),trace.timeline(),trace.messages(),trace.reviews(),trace.sendAttempts());
    }
    static IsoContextView context(Transaction transaction) {
        var map=transaction.getIsoContext();
        var selected=new LinkedHashMap<String,Object>();
        for(String key:List.of("profile","acquirerId","stan","rrn","mti","processingCode","transmissionDateTime","localTime","localDate","responseTimeoutMs")) selected.put(key,map.get(key));
        return StoredJson.read(selected,IsoContextView.class);
    }
    private static String amount(Transaction t) { return t.getAmountMinor()==null?null:t.getAmountMinor().toString(); }
}
