package vn.acq.simulator;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.port.ValidatedResponse;

class CashResultAuthorizationTest extends TransactionActionTest {
    @Test void onlyCreatorCanConfirmEvenWhenOtherActorIsAdmin() {
        UUID id=approved("CASH");
        error("CASH_RESULT_OWNER_REQUIRED",()->cashResults.record(admin,id,key(),new CashResultRequest("FULL_DISPENSED")));
        error("TRANSACTION_NOT_FOUND",()->cashResults.record(other,id,key(),new CashResultRequest("FULL_DISPENSED")));
        var receipt=cashResults.record(tester,id,key(),new CashResultRequest("FULL_DISPENSED"));
        assertEquals("FULL_DISPENSED",receipt.resultSnapshot().get("cashOutcome"));assertEquals("FULL_DISPENSED",queries.detail(tester,id,Locale.ENGLISH).cashOutcome());
        assertFalse(queries.detail(tester,id,Locale.ENGLISH).allowedActions().confirmCashResult());assertEquals(1,count("send_attempts"));
    }
    @Test void replaySameOutcomeAndConflictHaveAtomicReceiptsAndNoExtraEffect() {
        UUID id=approved("CASH");String key=key();var request=new CashResultRequest("NOT_DISPENSED");
        var first=cashResults.record(tester,id,key,request);long events=count("events");
        assertEquals(first.resultSnapshot(),cashResults.record(tester,id,key,request).resultSnapshot());assertEquals(events,count("events"));
        assertEquals("CASH_RESULT_ALREADY_RECORDED",cashResults.record(tester,id,key(),request).resultSnapshot().get("code"));assertEquals(events,count("events"));
        error("IDEMPOTENCY_CONFLICT",()->cashResults.record(tester,id,key,new CashResultRequest("FULL_DISPENSED")));
        error("CASH_RESULT_CONFLICT",()->cashResults.record(tester,id,key(),new CashResultRequest("FULL_DISPENSED")));
        assertEquals(3,count("submissions")); // create + first cash + second key/no-op
        assertFalse((Boolean)first.resultSnapshot().get("reversalAllowed"));assertEquals(1,count("transactions"));
    }
    @Test void lateTimeoutReviewAndWrongTypeStayBlockedIncludingAfterReview() {
        UUID id=create(new CreateTransactionRequest("CASH",atm,card,"10000"));UUID token=lifecycle.claim(id).orElseThrow().dispatchToken();begin(id,token);
        lifecycle.timeout(id,START.plusSeconds(5));lifecycle.apply(id,response(id,"00",ValidatedResponse.Outcome.APPROVED,"a"),START.plusSeconds(6));
        error("CASH_RESULT_NOT_ALLOWED",()->cashResults.record(tester,id,key(),new CashResultRequest("FULL_DISPENSED")));
        reviews.add(admin,id,new vn.acq.simulator.review.dto.ReviewRequest("MARKED_REVIEWED","Đã đối chiếu"));
        error("CASH_RESULT_NOT_ALLOWED",()->cashResults.record(tester,id,key(),new CashResultRequest("FULL_DISPENSED")));
        UUID retail=approved("RETAIL");error("NOT_CASH_TRANSACTION",()->cashResults.record(tester,retail,key(),new CashResultRequest("NOT_DISPENSED")));
        UUID normal=approved("CASH");lifecycle.apply(normal,response(normal,"05",ValidatedResponse.Outcome.DECLINED,"b"),START.plusSeconds(2));
        error("CASH_RESULT_NOT_ALLOWED",()->cashResults.record(tester,normal,key(),new CashResultRequest("NOT_DISPENSED")));
    }
    @Test void rollbackLeavesNoCashReceiptOrNotificationAndAdminCanConfirmOwnCash() {
        UUID id=approved("CASH");long receipts=count("submissions"),events=count("events");String key=key();
        assertThrows(IllegalStateException.class,()->new TransactionTemplate(manager).executeWithoutResult(tx->{cashResults.record(tester,id,key,new CashResultRequest("NOT_DISPENSED"));throw new IllegalStateException("rollback");}));
        assertEquals(receipts,count("submissions"));assertEquals(events,count("events"));assertEquals("NOT_ATTEMPTED",queries.detail(tester,id,Locale.ENGLISH).cashOutcome());
        UUID own=transactions.create(admin,key(),new CreateTransactionRequest("CASH",atm,anotherCard(admin),"10000")).data().transactionId();UUID token=lifecycle.claim(own).orElseThrow().dispatchToken();begin(own,token);var context=queries.detail(admin,own,Locale.ENGLISH).isoContext();lifecycle.apply(own,new ValidatedResponse(own,context.stan(),context.rrn(),"0210","00",ValidatedResponse.Outcome.APPROVED,null,Map.of(),"c".repeat(64)),START.plusSeconds(1));
        cashResults.record(admin,own,key(),new CashResultRequest("FULL_DISPENSED"));assertEquals("FULL_DISPENSED",queries.detail(admin,own,Locale.ENGLISH).cashOutcome());
    }
}
