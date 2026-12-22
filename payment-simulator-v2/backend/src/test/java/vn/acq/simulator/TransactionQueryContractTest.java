package vn.acq.simulator;

import java.util.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.port.ValidatedResponse;
import static org.junit.jupiter.api.Assertions.*;

class TransactionQueryContractTest extends TransactionDatabaseTest {
    @Test void terminalTypeFilterKeepsPosHistoryAndPaginationSeparateFromAtm() {
        UUID posTransaction = create(retail());
        create(new CreateTransactionRequest("BALANCE_INQUIRY",atm,card,null));
        var filter = filter(null,null,null,null,null,null);
        var posOnly = queries.list(tester,filter,"POS");
        assertEquals(1,posOnly.totalElements());
        assertEquals(posTransaction,posOnly.items().getFirst().transactionId());
        assertEquals(1,queries.list(tester,filter,"ATM").totalElements());
        assertEquals(2,queries.list(tester,filter).totalElements());
        assertThrows(ApiException.class,()->queries.list(tester,filter,"INVALID"));
    }
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    vn.acq.simulator.journal.service.JournalQueryService journalQueries;
    TransactionFilter filter(String type,UUID terminal,String status,Instant from,Instant to,String keyword) { return new TransactionFilter(type,terminal,status,from,to,keyword,0,20); }
    @Test void listAndDetailRespectOwnershipAndPreserveCatalogSnapshot() {
        UUID id=create(retail());
        transactions.create(other,UUID.randomUUID().toString(),new CreateTransactionRequest("RETAIL",pos,anotherCard(other),"10000"));
        jdbc.update("UPDATE terminals SET name='New name',active=false WHERE id=?",pos);jdbc.update("UPDATE users SET display_name='New name' WHERE id=?",tester.id());
        var own=queries.list(tester,filter(null,null,null,null,null,null));assertEquals(1,own.totalElements());
        assertEquals(2,queries.list(admin,filter(null,null,null,null,null,null)).totalElements());
        assertEquals("POS original",own.items().getFirst().terminal().name());assertEquals("tester",own.items().getFirst().requestedBy().displayName());
        assertEquals("TRANSACTION_NOT_FOUND",assertThrows(ApiException.class, () -> queries.detail(other,id,Locale.ENGLISH)).code());
        var detail=queries.detail(admin,id,Locale.ENGLISH);assertFalse(detail.timeline().isEmpty());assertTrue(detail.messages().isEmpty());assertTrue(detail.reviews().isEmpty());
    }
    @Test void filtersAreExactAndTimeRangeIsInclusiveExclusive() {
        UUID first=create(retail());clock.value=START.plusSeconds(10);UUID second=create(retail());
        var range=queries.list(tester,filter("RETAIL",pos,"ACCEPTED",START,START.plusSeconds(10),null));
        assertEquals(1,range.totalElements());assertEquals(first,range.items().getFirst().transactionId());
        assertEquals(first,queries.list(tester,filter(null,null,null,null,null,first.toString())).items().getFirst().transactionId());
        var detail=queries.detail(tester,second,Locale.ENGLISH);
        assertEquals(second,queries.list(tester,filter(null,null,null,null,null,detail.isoContext().rrn())).items().getFirst().transactionId());
        assertEquals(1,queries.list(tester,filter(null,null,null,null,null,detail.isoContext().stan())).totalElements());
        assertThrows(ApiException.class, () -> queries.list(tester,filter(null,null,null,null,null,"partial name")));
        assertThrows(ApiException.class, () -> queries.list(tester,new TransactionFilter(null,null,null,null,null,null,0,101)));
    }
    @Test void cashConfirmationBelongsOnlyToCreatorAndBigintEventIdsRemainStrings() {
        UUID id=create(new CreateTransactionRequest("CASH",atm,card,"10000"));UUID token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        jdbc.execute("ALTER TABLE events ALTER COLUMN id RESTART WITH 9007199254740993");
        lifecycle.apply(id,response(id,"00",ValidatedResponse.Outcome.APPROVED,"a"),START.plusSeconds(1));
        var own=queries.detail(tester,id,Locale.ENGLISH);assertTrue(own.allowedActions().confirmCashResult());
        assertFalse(queries.detail(admin,id,Locale.ENGLISH).allowedActions().confirmCashResult());
        assertTrue(new java.math.BigInteger(own.lastEventId()).compareTo(new java.math.BigInteger("9007199254740992"))>0);
        assertEquals(own.lastEventId(),own.timeline().getLast().eventId());
    }
    @Test void detailDoesNotMixOldProjectionWithNewJournalDuringConcurrentCommit() throws Exception {
        UUID id=create(retail()),token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        var response=response(id,"00",ValidatedResponse.Outcome.APPROVED,"a");
        var readParent=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        var once=new java.util.concurrent.atomic.AtomicBoolean(true);
        vn.acq.simulator.journal.service.JournalQueryService target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(journalQueries);
        org.mockito.Mockito.doAnswer(invocation -> {
            if(once.getAndSet(false)) { readParent.countDown();assertTrue(release.await(5,java.util.concurrent.TimeUnit.SECONDS)); }
            return invocation.callRealMethod();
        }).when(target).load(id);
        try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var read=pool.submit(() -> queries.detail(tester,id,Locale.ENGLISH));
            assertTrue(readParent.await(5,java.util.concurrent.TimeUnit.SECONDS));
            lifecycle.apply(id,response,START.plusSeconds(1));release.countDown();
            var snapshot=read.get(5,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals("SENDING",snapshot.deliveryStatus());
            assertFalse(snapshot.timeline().stream().anyMatch(e -> "RESPONSE_APPLIED".equals(e.eventType())));
            assertEquals("RESPONSE_RECEIVED",queries.detail(tester,id,Locale.ENGLISH).deliveryStatus());
        } finally { release.countDown(); }
    }
}
