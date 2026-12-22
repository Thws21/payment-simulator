package vn.acq.simulator;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.transaction.dto.CreateTransactionRequest;
import static org.junit.jupiter.api.Assertions.*;

class SubmissionConcurrencyTest extends TransactionDatabaseTest {
    @Test void concurrentSameActorKeyCreatesOneAggregateAndReplayKeepsId() throws Exception {
        String key=UUID.randomUUID().toString();var request=retail();
        try(var pool=Executors.newFixedThreadPool(6)) {
            var start=new CountDownLatch(1);var jobs=new ArrayList<Future<UUID>>();
            for(int i=0;i<6;i++) jobs.add(pool.submit(() -> { start.await();return transactions.create(tester,key,request).data().transactionId(); }));
            start.countDown();var ids=new HashSet<UUID>();for(var job:jobs) ids.add(job.get(10,TimeUnit.SECONDS));assertEquals(1,ids.size());
        }
        for(String table:List.of("transactions","transaction_processing","transaction_results","submissions")) assertEquals(1,count(table));
        assertEquals(0,count("send_attempts"));assertEquals(0,count("messages"));assertEquals(1,notifications.changes.size());
        assertEquals(List.of(true),notifications.committedVisibility);
        assertTrue(transactions.create(tester,key,request).replayed());
    }
    @Test void differentBodyConflictsAndOtherActorHasOwnKeyScope() {
        String key=UUID.randomUUID().toString();var first=transactions.create(tester,key,retail());
        assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(ApiException.class, () -> transactions.create(tester,key,new CreateTransactionRequest("RETAIL",pos,card,"20000"))).code());
        assertNotEquals(first.data().transactionId(),transactions.create(other,key,new CreateTransactionRequest("RETAIL",pos,anotherCard(other),"10000")).data().transactionId());
        assertEquals(first.data().transactionId(),submissions.resolve(tester,key).transactionId());
        assertEquals("SUBMISSION_NOT_FOUND_YET",assertThrows(ApiException.class, () -> submissions.resolve(admin,key)).code());
    }
    @Test void acceptedReplayPrecedesReadinessAndInactiveCatalogChecks() {
        String key=UUID.randomUUID().toString();var request=retail();var id=transactions.create(tester,key,request).data().transactionId();
        org.mockito.Mockito.when(readiness.ready()).thenReturn(false);
        jdbc.update("UPDATE terminals SET active=false WHERE id=?",pos);jdbc.update("UPDATE test_cards SET active=false WHERE id=?",card);
        assertEquals(id,transactions.create(tester,key,request).data().transactionId());
        assertEquals("ACQ_NOT_READY",assertThrows(ApiException.class, () -> transactions.create(tester,UUID.randomUUID().toString(),request)).code());
        assertEquals(1,count("submissions"));
    }
    @Test void rollbackLeavesNoReceiptNoStanAndNoNotification() {
        String key=UUID.randomUUID().toString();
        assertThrows(IllegalStateException.class, () -> new TransactionTemplate(manager).executeWithoutResult(status -> {
            transactions.create(tester,key,retail());throw new IllegalStateException("rollback");
        }));
        assertEquals(0,count("transactions"));assertEquals(0,count("submissions"));assertEquals(0,count("stan_counters"));
        assertTrue(notifications.changes.isEmpty());
        assertFalse(transactions.create(tester,key,retail()).replayed());
    }
    @Test void rejectsMalformedKeysAndRequestsWithoutMutation() {
        for(String key:new String[]{"1-1-1-1-1","bad",""}) assertEquals("INVALID_REQUEST",assertThrows(ApiException.class, () -> transactions.create(tester,key,retail())).code());
        assertThrows(ApiException.class, () -> new CreateTransactionRequest("REVERSAL",pos,card,"100"));
        assertThrows(ApiException.class, () -> new CreateTransactionRequest("BALANCE_INQUIRY",pos,card,"100"));
        assertEquals("AMOUNT_OUT_OF_RANGE",assertThrows(ApiException.class, () -> transactions.create(tester,UUID.randomUUID().toString(),new CreateTransactionRequest("RETAIL",pos,card,"10000000000"))).code());
        assertEquals(0,count("transactions"));
    }
    @Test void receiptTimestampIsStableAcrossCommittedReplay() {
        clock.value=START.plusNanos(123456789);
        String key=UUID.randomUUID().toString();var accepted=transactions.create(tester,key,retail());
        assertEquals(accepted.data().acceptedAt(),transactions.create(tester,key,retail()).data().acceptedAt());
    }
}
