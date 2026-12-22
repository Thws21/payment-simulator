package vn.acq.simulator;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.review.dto.ReviewRequest;
import vn.acq.simulator.transaction.port.ValidatedResponse;

class ReviewLifecycleTest extends TransactionActionTest {
    @Test void adminNotesAreAppendOnlyOwnerCanReadAndMarkOnlyRequired() {
        UUID id=approved("RETAIL");error("ACCESS_DENIED",()->reviews.add(tester,id,new ReviewRequest("NOTE_ADDED","Không có quyền")));
        var note=reviews.add(admin,id,new ReviewRequest("NOTE_ADDED","  Ghi chú kiểm tra  "));assertEquals("Ghi chú kiểm tra",note.note());assertEquals("NONE",note.reviewStatus());
        error("TRANSACTION_REVIEW_NOT_REQUIRED",()->reviews.add(admin,id,new ReviewRequest("MARKED_REVIEWED","Chưa có yêu cầu")));
        lifecycle.apply(id,response(id,"05",ValidatedResponse.Outcome.DECLINED,"b"),START.plusSeconds(2));
        reviews.add(admin,id,new ReviewRequest("MARKED_REVIEWED","Đã đối chiếu nguồn"));var view=queries.detail(tester,id,Locale.ENGLISH);
        assertEquals("REVIEWED",view.reviewStatus());assertEquals("APPROVED",view.businessOutcome());assertEquals(2,view.reviews().size());assertEquals("Ghi chú kiểm tra",view.reviews().stream().filter(n->n.reviewId().equals(note.reviewId())).findFirst().orElseThrow().note());
        lifecycle.apply(id,response(id,"05",ValidatedResponse.Outcome.DECLINED,"c"),START.plusSeconds(3));assertEquals("REQUIRED",queries.detail(tester,id,Locale.ENGLISH).reviewStatus());
        error("TRANSACTION_NOT_FOUND",()->queries.detail(other,id,Locale.ENGLISH));
    }
    @Test void rollbackAndInputValidationLeaveNoReviewOrEvent() {
        UUID id=approved("RETAIL");long events=count("events");
        assertThrows(IllegalStateException.class,()->new TransactionTemplate(manager).executeWithoutResult(tx->{reviews.add(admin,id,new ReviewRequest("NOTE_ADDED","rollback"));throw new IllegalStateException();}));
        assertEquals(0,count("transaction_reviews"));assertEquals(events,count("events"));
        error("INVALID_REQUEST",()->new ReviewRequest("NOTE_ADDED","   "));error("INVALID_REQUEST",()->new ReviewRequest("OTHER","note"));error("INVALID_REQUEST",()->new ReviewRequest("NOTE_ADDED","a".repeat(2001)));
        error("INVALID_REQUEST",()->new vn.acq.simulator.transaction.dto.ReversalRequest("a".repeat(501)));
        error("INVALID_REQUEST",()->new vn.acq.simulator.transaction.dto.CashResultRequest("PARTIAL"));
    }
    @Test void concurrentMarkReviewedCreatesOneImmutableReview() throws Exception {
        UUID id=approved("RETAIL");lifecycle.apply(id,response(id,"05",ValidatedResponse.Outcome.DECLINED,"b"),START.plusSeconds(2));
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start=new java.util.concurrent.CountDownLatch(1);var a=pool.submit(()->{start.await();try{reviews.add(admin,id,new ReviewRequest("MARKED_REVIEWED","Máy A"));return true;}catch(vn.acq.simulator.common.api.ApiException e){assertEquals("TRANSACTION_REVIEW_NOT_REQUIRED",e.code());return false;}});
            var b=pool.submit(()->{start.await();try{reviews.add(admin,id,new ReviewRequest("MARKED_REVIEWED","Máy B"));return true;}catch(vn.acq.simulator.common.api.ApiException e){assertEquals("TRANSACTION_REVIEW_NOT_REQUIRED",e.code());return false;}});
            start.countDown();assertNotEquals(a.get(10,java.util.concurrent.TimeUnit.SECONDS),b.get(10,java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(1,count("transaction_reviews"));assertEquals("APPROVED",queries.detail(tester,id,Locale.ENGLISH).businessOutcome());
    }
}
