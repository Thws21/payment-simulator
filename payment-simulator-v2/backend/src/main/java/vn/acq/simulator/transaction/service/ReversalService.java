package vn.acq.simulator.transaction.service;

import jakarta.persistence.EntityManager;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.card.service.CardDataService;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.persistence.StoredJson;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.integration.napas.repository.StanCounterRepository;
import vn.acq.simulator.integration.iso8583.NapasTransactionProfile;
import vn.acq.simulator.journal.entity.Message;
import vn.acq.simulator.journal.service.ExecutionJournalService;
import vn.acq.simulator.submission.dto.CommandReceipt;
import vn.acq.simulator.submission.service.*;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.entity.*;
import vn.acq.simulator.transaction.port.ConnectionReadiness;
import vn.acq.simulator.user.service.UserAccessService;

@Service
public class ReversalService {
    private final SubmissionService submissions;private final TransactionCommandAccess access;private final UserAccessService users;
    private final CardDataService cards;private final ReversalEligibilityService eligibility;private final StanCounterRepository counters;
    private final ExecutionJournalService journal;private final TransactionQueryService queries;private final ConnectionReadiness readiness;private final EntityManager em;private final Clock clock;
    public ReversalService(SubmissionService submissions,TransactionCommandAccess access,UserAccessService users,CardDataService cards,ReversalEligibilityService eligibility,
            StanCounterRepository counters,ExecutionJournalService journal,TransactionQueryService queries,ConnectionReadiness readiness,EntityManager em,Clock clock) {
        this.submissions=submissions;this.access=access;this.users=users;this.cards=cards;this.eligibility=eligibility;this.counters=counters;this.journal=journal;this.queries=queries;this.readiness=readiness;this.em=em;this.clock=clock;
    }
    @Transactional public TransactionView create(Actor actor,UUID originalId,String key,ReversalRequest request) {
        return queries.detail(actor,submit(actor,originalId,key,request).transactionId(),Locale.ROOT);
    }
    @Transactional public CommandReceipt submit(Actor actor,UUID originalId,String key,ReversalRequest request) {
        access.readable(actor,originalId,false);
        return submissions.execute(actor,key,new CanonicalCommand("CREATE_REVERSAL",originalId,Map.of("reason",request.reason())),()->accept(actor,originalId,request));
    }
    private CommandReceipt accept(Actor actor,UUID originalId,ReversalRequest request) {
        var user=users.lockActiveForCommand(actor.id());
        // Lock order: actor -> card -> original. Never hold original while waiting for card edit.
        UUID cardId=access.readable(actor,originalId,false).getTestCardId();cards.lockForReversal(cardId,users.requireActive(actor.id()));
        var original=access.readable(actor,originalId,true);
        if(!cardId.equals(original.getTestCardId()))throw new ApiException("REVERSAL_NOT_ALLOWED","ORIGINAL_CHANGED");
        UUID old=access.child(originalId);if(old!=null)throw new ApiException("REVERSAL_ALREADY_EXISTS",null,new ApiResponse.ErrorDetails(old));
        var decision=eligibility.evaluate(original,access.processing(originalId),access.result(originalId),false);
        if(!decision.allowed())throw new ApiException(decision.code(),decision.reasonCode());
        if(!readiness.ready())throw new ApiException("ACQ_NOT_READY");
        var snapshot=StoredJson.read(original.getTransactionSnapshot(),TransactionSnapshot.class);var source=TransactionQueryService.context(original);
        Instant at=clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);var utc=at.atZone(ZoneOffset.UTC);
        String stan=String.format(Locale.ROOT,"%06d",counters.next(utc.toLocalDate()).orElseThrow(()->new ApiException("ACQ_NOT_READY")));
        var context=new IsoContextView(source.profile(),source.acquirerId(),stan,source.rrn(),"0420",source.processingCode(),utc.format(DateTimeFormatter.ofPattern("MMddHHmmss",Locale.ROOT)),source.localTime(),source.localDate(),source.responseTimeoutMs());
        var stored=new LinkedHashMap<>(StoredJson.object(context));stored.put("originalFields",originalFields(original,snapshot,source));stored.put("originalResponseFields",originalResponse(access.result(originalId)));
        var child=new Transaction();child.setTransactionType("REVERSAL");child.setRequestedBy(actor.id());child.setOriginalTransactionId(originalId);child.setTerminalId(original.getTerminalId());child.setTestCardId(cardId);child.setAmountMinor(original.getAmountMinor());
        child.setTransactionSnapshot(StoredJson.object(new TransactionSnapshot(user,snapshot.terminal(),snapshot.card(),snapshot.settings())));child.setIsoContext(stored);em.persist(child);
        var p=new TransactionProcessing();p.setTransaction(child);p.setAcceptedAt(at);em.persist(p);
        var r=new TransactionResult();r.setTransaction(child);r.setBusinessOutcome(null);r.setReversalOutcome("NOT_EVALUATED");em.persist(r);
        journal.append(child.getId(),"REVERSAL_ACCEPTED",actor.id(),null,Map.of("originalTransactionId",originalId.toString(),"reason",request.reason(),"deliveryStatus","ACCEPTED"));
        journal.append(originalId,"REVERSAL_REQUESTED",actor.id(),null,Map.of("reversalTransactionId",child.getId().toString(),"reason",request.reason()));
        return new CommandReceipt(child.getId(),"CREATE_REVERSAL",Map.of("originalTransactionId",originalId.toString(),"transactionType","REVERSAL","amountMinor",original.getAmountMinor().toString(),"deliveryStatus","ACCEPTED","reversalOutcome","NOT_EVALUATED"),false);
    }
    private Map<String,String> originalFields(Transaction original,TransactionSnapshot snapshot,IsoContextView iso) {
        var terminal=snapshot.terminal();var f=new LinkedHashMap<String,String>();
        f.put("3",iso.processingCode());f.put("4",String.format(Locale.ROOT,"%012d",original.getAmountMinor()*100));f.put("7",iso.transmissionDateTime());f.put("11",iso.stan());f.put("12",iso.localTime());f.put("13",iso.localDate());
        f.put("18",terminal.mcc());f.put("32",iso.acquirerId());f.put("37",iso.rrn());f.put("41",terminal.tid());f.put("42","POS".equals(terminal.terminalType())?NapasTransactionProfile.midForWire(terminal.merchant().mid()):terminal.acceptorId());f.put("43",terminal.location()+" ".repeat(40-terminal.location().length()));f.put("49","704");return f;
    }
    private Map<String,String> originalResponse(TransactionResult result) {
        var f=new LinkedHashMap<String,String>();Message message=result.getResultMessageId()==null?null:em.find(Message.class,result.getResultMessageId());
        if(message!=null)for(String n:List.of("5","6","9","10","38","50","51","63")) {Object value=message.getSafeFields().get(n);if(value instanceof String text)f.put(n,text);}return f;
    }
}
