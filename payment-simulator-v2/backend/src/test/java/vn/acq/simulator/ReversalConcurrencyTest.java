package vn.acq.simulator;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.port.ValidatedResponse;

class ReversalConcurrencyTest extends TransactionActionTest {
    @Test void unverifiedPolicyBlocksAndNeverCreatesChild() {
        UUID id=approved("RETAIL");error("REVERSAL_POLICY_UNAVAILABLE",()->reversals.create(tester,id,key(),new ReversalRequest("Yêu cầu đảo")));
        assertFalse(queries.detail(tester,id,Locale.ENGLISH).reversalEligibility().allowed());assertEquals(1,count("transactions"));
        error("TRANSACTION_NOT_FOUND",()->reversals.create(other,id,key(),new ReversalRequest("Không sở hữu")));
    }
    @Test void syntheticVerifiedPolicyCreatesImmutableFullAmountChildWithReplayAndOneChild() {
        verifiedSyntheticPolicy();UUID id=approved("RETAIL");var before=queries.detail(tester,id,Locale.ENGLISH);String key=key();
        jdbc.update("UPDATE terminals SET active=false WHERE id=?",pos);jdbc.update("UPDATE test_cards SET active=false WHERE id=?",card);
        var child=reversals.create(tester,id,key,new ReversalRequest("  Đối chiếu thủ công  "));
        assertEquals("REVERSAL",child.transactionType());assertEquals(id,child.originalTransactionId());assertEquals(before.amountMinor(),child.amountMinor());assertEquals(before.transactionSnapshot().terminal(),child.transactionSnapshot().terminal());
        assertEquals(before.isoContext().rrn(),child.isoContext().rrn());assertNotEquals(before.isoContext().stan(),child.isoContext().stan());assertEquals("0420",child.isoContext().mti());
        org.mockito.Mockito.when(readiness.ready()).thenReturn(false);
        assertEquals(child.transactionId(),reversals.create(tester,id,key,new ReversalRequest("Đối chiếu thủ công")).transactionId());
        error("IDEMPOTENCY_CONFLICT",()->reversals.create(tester,id,key,new ReversalRequest("Nội dung khác")));
        error("REVERSAL_ALREADY_EXISTS",()->reversals.create(tester,id,key(),new ReversalRequest("Yêu cầu khác")));
        var after=queries.detail(tester,id,Locale.ENGLISH);assertEquals(before.businessOutcome(),after.businessOutcome());assertEquals(child.transactionId(),after.reversalTransactionId());
        UUID token=lifecycle.claim(child.transactionId()).orElseThrow().dispatchToken();assertTrue(lifecycle.beginSend(child.transactionId(),token,Map.of(),START));lifecycle.timeout(child.transactionId(),START.plusSeconds(5));
        error("REVERSAL_ALREADY_EXISTS",()->reversals.create(tester,id,key(),new ReversalRequest("Không retry")));assertEquals(2,count("transactions"));
    }
    @Test void twoKeysForAssignedTesterProduceOnlyOneChild() throws Exception {
        verifiedSyntheticPolicy();UUID id=approved("RETAIL");
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();try{return reversals.create(tester,id,key(),new ReversalRequest("Tester yêu cầu")).transactionId();}catch(vn.acq.simulator.common.api.ApiException e){assertEquals("REVERSAL_ALREADY_EXISTS",e.code());return null;}});
            var b=pool.submit(()->{start.await();try{return reversals.create(tester,id,key(),new ReversalRequest("Admin yêu cầu")).transactionId();}catch(vn.acq.simulator.common.api.ApiException e){assertEquals("REVERSAL_ALREADY_EXISTS",e.code());return null;}});
            start.countDown();UUID first=a.get(10,TimeUnit.SECONDS),second=b.get(10,TimeUnit.SECONDS);assertTrue((first==null)^(second==null));
        }
        assertEquals(2,count("transactions"));assertEquals(2,count("submissions"));
    }
    @Test void cashRequiresNotDispensedAndReviewDoesNotEnableUnknownOrInquiryReversal() {
        verifiedSyntheticPolicy();UUID cash=approved("CASH");error("REVERSAL_NOT_ALLOWED",()->reversals.create(tester,cash,key(),new ReversalRequest("Chưa xác nhận")));
        cashResults.record(tester,cash,key(),new CashResultRequest("NOT_DISPENSED"));assertTrue(queries.detail(tester,cash,Locale.ENGLISH).allowedActions().requestReversal());reversals.create(tester,cash,key(),new ReversalRequest("Không trả tiền"));
        UUID full=approved("CASH");cashResults.record(tester,full,key(),new CashResultRequest("FULL_DISPENSED"));error("REVERSAL_NOT_ALLOWED",()->reversals.create(tester,full,key(),new ReversalRequest("Đã trả đủ")));
        UUID pending=create(retail());UUID token=lifecycle.claim(pending).orElseThrow().dispatchToken();begin(pending,token);lifecycle.timeout(pending,START.plusSeconds(5));reviews.add(admin,pending,new vn.acq.simulator.review.dto.ReviewRequest("MARKED_REVIEWED","Đã kiểm tra"));error("REVERSAL_NOT_ALLOWED",()->reversals.create(tester,pending,key(),new ReversalRequest("Không suy đoán")));
        UUID inquiry=create(new CreateTransactionRequest("BALANCE_INQUIRY",atm,card,null));error("REVERSAL_NOT_ALLOWED",()->reversals.create(tester,inquiry,key(),new ReversalRequest("Không đảo inquiry")));
    }
    @Test void cardEditRaceCannotChangePayloadOrDeadlockReversalAndWireReferencesStayOriginal() throws Exception {
        verifiedSyntheticPolicy();UUID id=approved("RETAIL");
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);var edit=pool.submit(()->{start.await();error("TEST_CARD_DATA_IN_USE",()->cards.update(admin,card,new vn.acq.simulator.card.dto.TestCardRequest(null,CardDatabaseTest.PAN,CardDatabaseTest.EXPIRY,CardDatabaseTest.TRACK,null)));return true;});
            var reverse=pool.submit(()->{start.await();return reversals.create(tester,id,key(),new ReversalRequest("Card lock trước parent"));});start.countDown();assertTrue(edit.get(10,TimeUnit.SECONDS));var child=reverse.get(10,TimeUnit.SECONDS);
            var original=queries.detail(tester,id,Locale.ENGLISH);assertEquals(original.transactionSnapshot().terminal(),child.transactionSnapshot().terminal());
            var stored=jdbc.queryForMap("SELECT iso_context->'originalFields' AS original FROM transactions WHERE id=?",child.transactionId());assertNotNull(stored.get("original"));
            assertFalse(jdbc.queryForObject("SELECT iso_context::text FROM transactions WHERE id=?",String.class,child.transactionId()).contains(CardDatabaseTest.PAN));
        }
    }
    @Test void concurrentFullDispenseAndReversalCannotProduceBothFullCashAndChild() throws Exception {
        verifiedSyntheticPolicy();UUID id=approved("CASH");
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);var cash=pool.submit(()->{start.await();return cashResults.record(tester,id,key(),new CashResultRequest("FULL_DISPENSED"));});
            var reverse=pool.submit(()->{start.await();error("REVERSAL_NOT_ALLOWED",()->reversals.create(tester,id,key(),new ReversalRequest("Cùng lúc xác nhận")));return true;});start.countDown();cash.get(10,TimeUnit.SECONDS);assertTrue(reverse.get(10,TimeUnit.SECONDS));
        }
        var view=queries.detail(tester,id,Locale.ENGLISH);assertEquals("FULL_DISPENSED",view.cashOutcome());assertNull(view.reversalTransactionId());assertEquals(1,count("transactions"));
    }
    @Test void declinedAndKnownNotSentCannotBecomeReversalEvenWithSyntheticPolicy() {
        verifiedSyntheticPolicy();UUID declined=create(retail());UUID token=lifecycle.claim(declined).orElseThrow().dispatchToken();begin(declined,token);
        lifecycle.apply(declined,response(declined,"05",ValidatedResponse.Outcome.DECLINED,"d"),START.plusSeconds(1));error("REVERSAL_NOT_ALLOWED",()->reversals.create(tester,declined,key(),new ReversalRequest("Declined")));
        UUID notSent=create(retail());UUID second=lifecycle.claim(notSent).orElseThrow().dispatchToken();begin(notSent,second);lifecycle.sendFailed(notSent,second,vn.acq.simulator.transaction.service.TransactionLifecycleService.SendCertainty.NOT_SENT,vn.acq.simulator.transaction.service.TransactionLifecycleService.TransportError.NOT_CONNECTED,START);
        error("REVERSAL_NOT_ALLOWED",()->reversals.create(tester,notSent,key(),new ReversalRequest("Chưa gửi")));assertEquals(2,count("transactions"));
    }
}
