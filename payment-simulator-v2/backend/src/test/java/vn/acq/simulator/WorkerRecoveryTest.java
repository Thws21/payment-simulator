package vn.acq.simulator;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.transaction.worker.*;
import vn.acq.simulator.transaction.port.*;
import vn.acq.simulator.card.service.CardDataService;
import vn.acq.simulator.integration.iso8583.*;
import vn.acq.simulator.integration.iso8583.codec.*;

@Import({DispatchStore.class,InboundJournal.class})
class WorkerRecoveryTest extends TransactionActionTest {
    @Test void reversalIsDispatchedAndMatchedWithoutChangingOriginalApproval() {
        verifiedSyntheticPolicy();
        for (String type : List.of("RETAIL", "CASH")) {
            for (String rc : List.of("00", "94")) {
                UUID original = approved(type);
                if (type.equals("CASH")) {
                    cashResults.record(tester, original, key(), new vn.acq.simulator.transaction.dto.CashResultRequest("NOT_DISPENSED"));
                }
                String requestKey = key();
                var reason = new vn.acq.simulator.transaction.dto.ReversalRequest("Manual simulator reversal");
                UUID child = reversals.create(tester, original, requestKey, reason).transactionId();
                var writes = new AtomicInteger();
                worker((message, callbacks) -> {
                    callbacks.beforeWrite();
                    writes.incrementAndGet();
                    var request = new NapasCodec().decodeBody(message.body());
                    assertEquals("0420", request.mti());
                    assertEquals(42, request.text(90).length());
                    var fields = new TreeMap<Integer,String>();
                    for (int de : new int[]{2,3,4,7,11,32,37,41,49}) fields.put(de, request.text(de));
                    fields.put(39, rc);
                    receiver().receive(new NapasCodec().encodeBody(IsoMessage.text("0430", fields, false)), START.plusSeconds(1));
                    callbacks.afterWrite();
                    return new TransactionTransport.WriteEvidence(TransactionTransport.WriteState.WRITTEN, message.body().length, null);
                }).processNext();
                var result = queries.detail(tester, child, Locale.ENGLISH);
                assertEquals("RESPONSE_RECEIVED", result.deliveryStatus());
                assertEquals(rc.equals("00") ? "ACKNOWLEDGED" : "REJECTED", result.reversalOutcome());
                assertEquals("NONE", result.reviewStatus());
                assertEquals("APPROVED", queries.detail(tester, original, Locale.ENGLISH).businessOutcome());
                assertEquals(child, reversals.create(tester, original, requestKey, reason).transactionId());
                worker((message, callbacks) -> { fail("Replayed reversal must not be sent again"); return null; }).processNext();
                assertEquals(1, writes.get());
            }
        }
    }
    @Autowired DispatchStore store;
    @Autowired InboundJournal inbound;
    @Autowired CardDataService cardData;
    final NapasMessageAdapter iso=new NapasMessageAdapter(new NapasTransactionProfile(),new NapasResponseValidator(KEY));
    TransactionWorker worker(TransactionTransport transport) { return new TransactionWorker(store,lifecycle,cardData,iso,transport,readiness,clock); }
    FinancialResponseReceiver receiver() { return new FinancialResponseReceiver(store,iso,lifecycle,inbound); }
    byte[] response(PreparedMessage message,String rc) {
        var request=new NapasCodec().decodeBody(message.body());var fields=new TreeMap<Integer,String>();
        for(int n:new int[]{2,3,4,7,11,32,37,41,49})fields.put(n,request.text(n));fields.put(39,rc);
        return new NapasCodec().encodeBody(IsoMessage.text("0210",fields,false));
    }
    @Test void durableIntentAndProofCommitBeforeWriteAndResponseBeforeWrittenDoesNotRegress() {
        UUID id=create(retail());var receiver=receiver();var sent=new AtomicInteger();
        worker((message,callbacks)-> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());callbacks.beforeWrite();
            assertEquals(1,count("send_attempts"));assertEquals("SENDING",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());
            assertFalse(jdbc.queryForObject("SELECT iso_context::text FROM transactions WHERE id=?",String.class,id).contains(CardDatabaseTest.PAN));
            sent.incrementAndGet();receiver.receive(response(message,"00"),START.plusSeconds(1));callbacks.afterWrite();
            return new TransactionTransport.WriteEvidence(TransactionTransport.WriteState.WRITTEN,message.body().length,null);
        }).processNext();
        assertEquals(1,sent.get());assertEquals("RESPONSE_RECEIVED",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());
        assertEquals("APPROVED",queries.detail(tester,id,Locale.ENGLISH).businessOutcome());assertEquals("WRITE_COMPLETED",jdbc.queryForObject("SELECT result FROM send_attempts",String.class));
        worker((m,c)-> {fail("must not resend");return null;}).processNext();
    }
    @Test void restartReleasesOnlyClaimsWithoutIntentAndNeverReplaysUncertainWrites() {
        UUID accepted=create(retail());lifecycle.claim(accepted).orElseThrow();
        UUID pending=create(retail());var token=lifecycle.claim(pending).orElseThrow().dispatchToken();begin(pending,token);lifecycle.written(pending,token,START.plusMillis(1));
        new RecoveryService(store,lifecycle,clock).recover();
        assertNull(jdbc.queryForObject("SELECT dispatch_token FROM transaction_processing WHERE transaction_id=?",UUID.class,accepted));
        assertEquals("SENT_UNKNOWN",queries.detail(tester,pending,Locale.ENGLISH).deliveryStatus());assertEquals("REQUIRED",queries.detail(tester,pending,Locale.ENGLISH).reviewStatus());
        assertEquals("WRITE_COMPLETED",jdbc.queryForObject("SELECT result FROM send_attempts WHERE transaction_id=?",String.class,pending));
        var writes=new AtomicInteger();worker((m,c)-> {c.beforeWrite();writes.incrementAndGet();c.afterWrite();return new TransactionTransport.WriteEvidence(TransactionTransport.WriteState.WRITTEN,m.body().length,null);}).processNext();
        assertEquals(1,writes.get());new RecoveryService(store,lifecycle,clock).recover();
        worker((m,c)-> {fail("uncertain must never replay");return null;}).processNext();
    }
    @Test void staleTokenFailsBeforeIoAndNoReadinessNeverLazilyConnects() {
        UUID id=create(retail());
        org.mockito.Mockito.when(readiness.ready()).thenReturn(false);
        worker((m,c)-> {fail("unready transport");return null;}).processNext();assertEquals(0,count("send_attempts"));
        org.mockito.Mockito.when(readiness.ready()).thenReturn(true);
        worker((m,c)-> {
            jdbc.update("UPDATE transaction_processing SET dispatch_token=? WHERE transaction_id=?",UUID.randomUUID(),id);
            assertThrows(RuntimeException.class,c::beforeWrite);
            return new TransactionTransport.WriteEvidence(TransactionTransport.WriteState.NOT_SENT,0,"BEFORE_WRITE_FAILED");
        }).processNext();assertEquals(0,count("messages"));assertEquals(0,count("send_attempts"));
    }
    @Test void timeoutLateDuplicateConflictAndUnmatchedKeepAllEvidence() {
        UUID id=create(retail());var wires=new ArrayList<PreparedMessage>();
        worker((m,c)-> {c.beforeWrite();c.afterWrite();wires.add(m);return new TransactionTransport.WriteEvidence(TransactionTransport.WriteState.WRITTEN,m.body().length,null);}).processNext();
        clock.value=START.plusSeconds(6);new TimeoutWorker(store,lifecycle,clock).sweep();
        assertEquals("TIMED_OUT",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());var receiver=receiver();
        receiver.receive(response(wires.getFirst(),"00"),clock.instant());receiver.receive(response(wires.getFirst(),"00"),clock.instant());receiver.receive(response(wires.getFirst(),"05"),clock.instant());
        var detail=queries.detail(tester,id,Locale.ENGLISH);assertEquals("APPROVED",detail.businessOutcome());assertEquals("REQUIRED",detail.reviewStatus());
        assertTrue(detail.timeline().stream().anyMatch(e->e.eventType().equals("RESPONSE_LATE")));assertTrue(detail.timeline().stream().anyMatch(e->e.eventType().equals("RESPONSE_CONFLICT")));
        receiver.receive("garbage".getBytes(java.nio.charset.StandardCharsets.US_ASCII),clock.instant());
        assertEquals(5,count("messages"));assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM messages WHERE transaction_id IS NULL",Integer.class));
    }
    @Test void durableProofMatchesAfterRecoveryAndWrongPanCannotMutateTransaction() {
        UUID id=create(retail());var wire=new ArrayList<PreparedMessage>();
        worker((m,c)->{c.beforeWrite();c.afterWrite();wire.add(m);return new TransactionTransport.WriteEvidence(TransactionTransport.WriteState.WRITTEN,m.body().length,null);}).processNext();
        new RecoveryService(store,lifecycle,clock).recover();assertEquals("SENT_UNKNOWN",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());
        var decoded=new NapasCodec().decodeBody(response(wire.getFirst(),"00"));var fields=new TreeMap<Integer,String>();decoded.fields().keySet().forEach(n->fields.put(n,decoded.text(n)));fields.put(2,"9999990000000099");
        receiver().receive(new NapasCodec().encodeBody(IsoMessage.text("0210",fields,false)),START.plusSeconds(1));
        assertEquals("SENT_UNKNOWN",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());
        receiver().receive(response(wire.getFirst(),"00"),START.plusSeconds(2));var detail=queries.detail(tester,id,Locale.ENGLISH);
        assertEquals("APPROVED",detail.businessOutcome());assertEquals("REQUIRED",detail.reviewStatus());assertEquals("RESPONSE_RECEIVED",detail.deliveryStatus());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM messages WHERE transaction_id IS NULL AND parse_error='INVALID_CORRELATION'",Integer.class));
    }
    @Test void concurrentWorkersCreateOneAttemptAndPreparationFailureCannotLoop() throws Exception {
        UUID id=create(retail());var writes=new AtomicInteger();
        TransactionTransport transport=(m,c)-> {c.beforeWrite();writes.incrementAndGet();c.afterWrite();return new TransactionTransport.WriteEvidence(TransactionTransport.WriteState.WRITTEN,m.body().length,null);};
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var latch=new java.util.concurrent.CountDownLatch(1);var first=pool.submit(()->{latch.await();worker(transport).processNext();return true;});var second=pool.submit(()->{latch.await();worker(transport).processNext();return true;});
            latch.countDown();first.get(10,java.util.concurrent.TimeUnit.SECONDS);second.get(10,java.util.concurrent.TimeUnit.SECONDS);
        }
        assertEquals(1,writes.get());assertEquals(1,count("send_attempts"));
        UUID invalid=create(retail());jdbc.update("UPDATE transactions SET iso_context=jsonb_set(iso_context,'{processingCode}','\"010000\"') WHERE id=?",invalid);
        worker((m,c)-> {fail("invalid profile cannot reach transport");return null;}).processNext();
        assertEquals("FAILED_NOT_SENT",queries.detail(tester,invalid,Locale.ENGLISH).deliveryStatus());
        worker((m,c)-> {fail("cannot loop failed preparation");return null;}).processNext();
    }
}
