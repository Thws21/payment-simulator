package vn.acq.simulator;

import java.util.*;
import java.time.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import vn.acq.simulator.transaction.port.ValidatedResponse;
import static org.junit.jupiter.api.Assertions.*;

class LifecycleAtomicityTest extends TransactionDatabaseTest {
    @Test void responseBeforeWriteCallbackCannotRegressAndDuplicateIsJournaled() {
        UUID id=create(retail()),token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        lifecycle.apply(id,response(id,"00",ValidatedResponse.Outcome.APPROVED,"a"),START.plusSeconds(1));
        lifecycle.written(id,token,START.plusMillis(1100));
        lifecycle.apply(id,response(id,"00",ValidatedResponse.Outcome.APPROVED,"a"),START.plusSeconds(2));
        var detail=queries.detail(tester,id,Locale.ENGLISH);
        assertEquals("RESPONSE_RECEIVED",detail.deliveryStatus());assertEquals("APPROVED",detail.businessOutcome());
        assertEquals(3,detail.messages().size());assertEquals(1,count("send_attempts"));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM events WHERE event_type='RESPONSE_APPLIED'",Integer.class));
        assertTrue(detail.timeline().stream().anyMatch(event -> "RESPONSE_DUPLICATE".equals(event.eventType())));
        String json=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(detail).toString();
        assertFalse(json.contains(CardDatabaseTest.PAN));assertFalse(json.contains(CardDatabaseTest.TRACK));assertFalse(json.contains("dispatchToken"));assertFalse(json.contains("fingerprint"));
        assertFalse(json.contains("synthetic-pin-block"));assertFalse(json.contains("synthetic-mac"));
    }
    @Test void lateApprovalRetainsTimeoutAndNeverEnablesCashDispense() {
        UUID id=create(new vn.acq.simulator.transaction.dto.CreateTransactionRequest("CASH",atm,card,"10000"));
        UUID token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        assertTrue(lifecycle.timeout(id,START.plusSeconds(5)));
        lifecycle.apply(id,response(id,"00",ValidatedResponse.Outcome.APPROVED,"a"),START.plusSeconds(6));
        var detail=queries.detail(tester,id,Locale.ENGLISH);
        assertEquals("APPROVED",detail.businessOutcome());assertEquals("REQUIRED",detail.reviewStatus());
        assertNotNull(detail.timedOutAt());assertFalse(detail.allowedActions().confirmCashResult());
        lifecycle.apply(id,response(id,"05",ValidatedResponse.Outcome.DECLINED,"b"),START.plusSeconds(7));
        assertEquals("APPROVED",queries.detail(tester,id,Locale.ENGLISH).businessOutcome());
        assertEquals(3,count("messages"));
    }
    @Test void staleTokenCannotCreateIntentAndRollbackCannotLeaveOutbound() {
        UUID id=create(retail()),token=lifecycle.claim(id).orElseThrow().dispatchToken();
        assertFalse(lifecycle.beginSend(id,UUID.randomUUID(),Map.of(),START));
        int notificationsBefore=notifications.changes.size();
        assertThrows(IllegalStateException.class, () -> new TransactionTemplate(manager).executeWithoutResult(status -> {
            begin(id,token);throw new IllegalStateException("rollback");
        }));
        assertEquals(0,count("messages"));assertEquals(0,count("send_attempts"));assertEquals(notificationsBefore,notifications.changes.size());
        assertEquals("ACCEPTED",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());
    }
    @Test void timeoutResponseRaceHasOnePrimaryResultAndConsistentProjection() throws Exception {
        UUID id=create(retail()),token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        var response=response(id,"00",ValidatedResponse.Outcome.APPROVED,"a");
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            var timeout=pool.submit(() -> { start.await();return lifecycle.timeout(id,START.plusSeconds(6)); });
            var inbound=pool.submit(() -> { start.await();lifecycle.apply(id,response,START.plusSeconds(6));return true; });
            start.countDown();timeout.get(10,TimeUnit.SECONDS);assertTrue(inbound.get(10,TimeUnit.SECONDS));
        }
        var detail=queries.detail(tester,id,Locale.ENGLISH);
        assertEquals("RESPONSE_RECEIVED",detail.deliveryStatus());assertEquals("APPROVED",detail.businessOutcome());assertEquals("REQUIRED",detail.reviewStatus());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM events WHERE event_type='RESPONSE_APPLIED'",Integer.class));
    }
    @Test void foreignCorrelationIsRejectedAndNoPrematureTimeout() {
        UUID id=create(retail()),foreign=create(retail()),token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        assertFalse(lifecycle.timeout(id,START.plusSeconds(4)));
        assertThrows(IllegalArgumentException.class, () -> lifecycle.apply(id,response(foreign,"00",ValidatedResponse.Outcome.APPROVED,"a"),START.plusSeconds(1)));
        assertEquals(1,count("messages"));assertEquals("SENDING",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());
    }
    @Test void failedNotSentAndUncertainRemainDifferentAndNeverGetAnotherAttempt() {
        UUID first=create(retail()),firstToken=lifecycle.claim(first).orElseThrow().dispatchToken();begin(first,firstToken);
        assertTrue(lifecycle.sendFailed(first,firstToken,vn.acq.simulator.transaction.service.TransactionLifecycleService.SendCertainty.NOT_SENT,
            vn.acq.simulator.transaction.service.TransactionLifecycleService.TransportError.NOT_CONNECTED,START.plusSeconds(1)));
        var notSent=queries.detail(tester,first,Locale.ENGLISH);assertEquals("FAILED_NOT_SENT",notSent.deliveryStatus());assertEquals("NOT_EVALUATED",notSent.businessOutcome());
        assertTrue(lifecycle.claim(first).isEmpty());assertFalse(lifecycle.beginSend(first,firstToken,Map.of(),START.plusSeconds(2)));
        UUID second=create(retail()),token=lifecycle.claim(second).orElseThrow().dispatchToken();begin(second,token);
        assertTrue(lifecycle.sendFailed(second,token,vn.acq.simulator.transaction.service.TransactionLifecycleService.SendCertainty.UNCERTAIN,
            vn.acq.simulator.transaction.service.TransactionLifecycleService.TransportError.WRITE_TIMEOUT,START.plusSeconds(1)));
        var unknown=queries.detail(tester,second,Locale.ENGLISH);assertEquals("SENT_UNKNOWN",unknown.deliveryStatus());assertEquals("UNKNOWN",unknown.businessOutcome());assertEquals("REQUIRED",unknown.reviewStatus());
        assertTrue(lifecycle.claim(second).isEmpty());assertEquals(2,count("send_attempts"));
    }
    @Test void concurrentClaimsCreateExactlyOneIntent() throws Exception {
        UUID id=create(retail());
        try(var pool=Executors.newFixedThreadPool(4)) {
            var start=new CountDownLatch(1);var jobs=new ArrayList<Future<Boolean>>();
            for(int i=0;i<4;i++) jobs.add(pool.submit(() -> { start.await();var claim=lifecycle.claim(id);return claim.isPresent() && lifecycle.beginSend(id,claim.get().dispatchToken(),Map.of(),START); }));
            start.countDown();int won=0;for(var job:jobs) if(job.get(10,TimeUnit.SECONDS)) won++;assertEquals(1,won);
        }
        assertEquals(1,count("send_attempts"));assertEquals(1,count("messages"));
    }
    @Test void upstreamTimeoutCodeIsAReceivedDeclineNotALocalTimeout() {
        UUID id=create(retail()),token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        lifecycle.apply(id,response(id,"68",ValidatedResponse.Outcome.DECLINED,"c"),START.plusSeconds(1));
        var detail=queries.detail(tester,id,Locale.ENGLISH);
        assertEquals("RESPONSE_RECEIVED",detail.deliveryStatus());assertEquals("DECLINED",detail.businessOutcome());assertEquals("68",detail.responseCode());
        assertNull(detail.timedOutAt());assertFalse(lifecycle.timeout(id,START.plusSeconds(6)));
    }
    @Test void normalizedBalanceContainsOnlyAvailableBalance() {
        UUID id=create(new vn.acq.simulator.transaction.dto.CreateTransactionRequest("BALANCE_INQUIRY",pos,card,null));
        UUID token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        var proof=response(id,"00",ValidatedResponse.Outcome.APPROVED,"a");
        var response=new ValidatedResponse(id,proof.stan(),proof.rrn(),proof.mti(),proof.responseCode(),proof.outcome(),
            new vn.acq.simulator.transaction.dto.InquiryResult.Balance("VALID","100000"),proof.safeFields(),proof.fingerprint());
        lifecycle.apply(id,response,START.plusSeconds(1));
        var data=new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(queries.detail(tester,id,Locale.ENGLISH).resultData());
        assertEquals(2,data.size());assertEquals("100000",data.path("availableBalanceMinor").asText());assertFalse(data.has("ledgerBalanceMinor"));
    }
}
