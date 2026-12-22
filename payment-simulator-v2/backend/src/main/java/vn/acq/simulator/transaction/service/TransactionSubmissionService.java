package vn.acq.simulator.transaction.service;

import jakarta.persistence.EntityManager;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.math.BigInteger;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.card.service.CardDataService;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.common.persistence.StoredJson;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.integration.napas.repository.StanCounterRepository;
import vn.acq.simulator.journal.service.ExecutionJournalService;
import vn.acq.simulator.submission.dto.CommandReceipt;
import vn.acq.simulator.submission.service.*;
import vn.acq.simulator.terminal.service.TerminalService;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.entity.*;
import vn.acq.simulator.transaction.port.ConnectionReadiness;
import vn.acq.simulator.user.service.UserAccessService;

@Service
public class TransactionSubmissionService {
    private final SubmissionService submissions;
    private final UserAccessService users;
    private final TerminalService terminals;
    private final CardDataService cards;
    private final StanCounterRepository counters;
    private final ExecutionJournalService journal;
    private final TransactionQueryService queries;
    private final TransactionIsoSettings settings;
    private final ConnectionReadiness readiness;
    private final EntityManager em;
    private final Clock clock;
    public TransactionSubmissionService(SubmissionService submissions,UserAccessService users,TerminalService terminals,CardDataService cards,
            StanCounterRepository counters,ExecutionJournalService journal,TransactionQueryService queries,TransactionIsoSettings settings,
            ConnectionReadiness readiness,EntityManager em,Clock clock) {
        this.submissions=submissions;this.users=users;this.terminals=terminals;this.cards=cards;this.counters=counters;
        this.journal=journal;this.queries=queries;this.settings=settings;this.readiness=readiness;this.em=em;this.clock=clock;
    }
    @Transactional
    public TransactionSubmissionResult create(Actor actor,String key,CreateTransactionRequest input) {
        var body=new LinkedHashMap<String,Object>();body.put("transactionType",input.transactionType());body.put("terminalId",input.terminalId().toString());
        body.put("testCardId",input.testCardId().toString());body.put("amountMinor",input.amountMinor());
        var receipt=submissions.execute(actor,key,new CanonicalCommand("CREATE_TRANSACTION",null,body), () -> accept(actor,input));
        return new TransactionSubmissionResult(receipt.replayed(),queries.receipt(actor,receipt.transactionId()));
    }
    private CommandReceipt accept(Actor actor,CreateTransactionRequest input) {
        var user=users.lockActiveForCommand(actor.id());
        if(!readiness.ready()) throw new ApiException("ACQ_NOT_READY");
        var config=settings.requireConfigured();
        Long amount=null;
        if(input.amountMinor()!=null) {
            BigInteger value=new BigInteger(input.amountMinor());
            if(value.signum()<=0 || value.compareTo(BigInteger.valueOf(9999999999L))>0) throw new ApiException("AMOUNT_OUT_OF_RANGE");
            amount=value.longValueExact();
        }
        var card=cards.requireActive(input.testCardId(),users.requireActive(actor.id()));
        var terminal=terminals.requireForTransaction(input.terminalId(),input.transactionType());
        Instant acceptedAt=clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var utc=acceptedAt.atZone(ZoneOffset.UTC);var local=acceptedAt.atZone(ZoneOffset.ofHours(7));
        int next=counters.next(utc.toLocalDate()).orElseThrow(() -> new ApiException("ACQ_NOT_READY"));
        String stan=String.format(Locale.ROOT,"%06d",next);
        String rrn=String.format(Locale.ROOT,"%d%03d%02d%06d",utc.getYear()%10,utc.getDayOfYear(),utc.getHour(),next);
        String processing=switch(input.transactionType()) { case "RETAIL" -> "000000";case "CASH" -> "010000";case "BALANCE_INQUIRY" -> "300000";default -> "350000"; };
        var context=new IsoContextView(config.profile(),config.acquirerId(),stan,rrn,"0200",processing,
            utc.format(DateTimeFormatter.ofPattern("MMddHHmmss",Locale.ROOT)),local.format(DateTimeFormatter.ofPattern("HHmmss",Locale.ROOT)),
            local.format(DateTimeFormatter.ofPattern("MMdd",Locale.ROOT)),config.responseTimeoutMs());
        Transaction transaction=new Transaction();transaction.setTransactionType(input.transactionType());transaction.setRequestedBy(actor.id());
        transaction.setTerminalId(input.terminalId());transaction.setTestCardId(input.testCardId());transaction.setAmountMinor(amount);
        transaction.setTransactionSnapshot(StoredJson.object(new TransactionSnapshot(user,terminal,card,config)));transaction.setIsoContext(StoredJson.object(context));em.persist(transaction);
        TransactionProcessing processingRow=new TransactionProcessing();processingRow.setTransaction(transaction);processingRow.setAcceptedAt(acceptedAt);em.persist(processingRow);
        TransactionResult result=new TransactionResult();result.setTransaction(transaction);result.setBusinessOutcome("NOT_EVALUATED");
        if("CASH".equals(input.transactionType())) result.setCashOutcome("NOT_ATTEMPTED");em.persist(result);
        journal.append(transaction.getId(),"TRANSACTION_ACCEPTED",actor.id(),null,Map.of("deliveryStatus","ACCEPTED"));
        return new CommandReceipt(transaction.getId(),"CREATE_TRANSACTION",Map.of("transactionId",transaction.getId().toString(),"commandType","CREATE_TRANSACTION"),false);
    }
}
