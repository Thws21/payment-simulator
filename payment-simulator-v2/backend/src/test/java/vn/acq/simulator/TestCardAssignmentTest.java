package vn.acq.simulator;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.transaction.dto.*;
import static org.junit.jupiter.api.Assertions.*;

class TestCardAssignmentTest extends TransactionActionTest {
    @Test void responsibleFilterCombinesOwnershipSearchAndPaginationWithoutBroadeningTesterAccess() {
        UUID free=anotherCard(admin);
        assertEquals(2,cards.list(admin,null,null,0,20,false,null).totalElements());
        var adminCards=cards.list(admin,null,null,0,20,false,"ADMIN");
        assertEquals(1,adminCards.totalElements());
        assertEquals(free,adminCards.items().getFirst().id());
        assertEquals(card,cards.list(admin,true,"Shared",0,1,false,tester.id().toString()).items().getFirst().id());
        assertEquals(0,cards.list(admin,null,null,0,20,false,other.id().toString()).totalElements());
        assertEquals(0,cards.list(tester,null,null,0,20,false,"ADMIN").totalElements());
        assertEquals(0,cards.list(tester,null,null,0,20,false,other.id().toString()).totalElements());
        cards.assign(admin,free,tester.id());
        var secondPage=cards.list(admin,null,null,1,1,false,tester.id().toString());
        assertEquals(2,secondPage.totalElements());
        assertEquals(1,secondPage.items().size());
        error("INVALID_REQUEST",()->cards.list(admin,null,null,0,20,false,"invalid"));
    }
    @Test void catalogsAndCommandsRespectExclusiveOwnershipIncludingAdmin() {
        UUID free=anotherCard(admin);
        assertEquals(2,cards.list(admin,true,null,0,20).totalElements());
        var adminChoices=cards.list(admin,true,null,0,20,true);
        assertEquals(1,adminChoices.totalElements());
        assertEquals(free,adminChoices.items().getFirst().id());
        assertEquals(1,cards.list(tester,true,null,0,20,true).totalElements());
        assertEquals(0,cards.list(other,true,null,0,20).totalElements());
        error("TEST_CARD_NOT_FOUND",()->cards.get(other,card));
        error("TEST_CARD_NOT_FOUND",()->cards.get(tester,free));
        error("TEST_CARD_NOT_ASSIGNED",()->transactions.create(other,key(),retail()));
        error("TEST_CARD_NOT_ASSIGNED",()->transactions.create(admin,key(),retail()));
        error("TEST_CARD_NOT_ASSIGNED",()->transactions.create(tester,key(),new CreateTransactionRequest("RETAIL",pos,free,"10000")));
        assertNotNull(transactions.create(admin,key(),new CreateTransactionRequest("RETAIL",pos,free,"10000")).data().transactionId());
        error("ACCESS_DENIED",()->cards.assign(tester,card,other.id()));
        assertEquals(tester.id(),cards.get(admin,card).assignedTesterId());
    }

    @Test void assignmentAndRevocationPreserveHistoryAndRequireActiveTester() {
        error("ASSIGNED_TESTER_UNAVAILABLE",()->cards.assign(admin,card,admin.id()));
        error("ASSIGNED_TESTER_UNAVAILABLE",()->cards.assign(admin,card,UUID.randomUUID()));
        jdbc.update("UPDATE users SET status='LOCKED' WHERE id=?",other.id());
        error("ASSIGNED_TESTER_UNAVAILABLE",()->cards.assign(admin,card,other.id()));
        jdbc.update("UPDATE users SET status='ACTIVE' WHERE id=?",other.id());
        UUID original=approved("RETAIL");
        var before=queries.detail(tester,original,Locale.ENGLISH);
        cards.assign(admin,card,other.id());
        assertEquals(0,cards.list(tester,true,null,0,20).totalElements());
        assertEquals(1,cards.list(other,true,null,0,20).totalElements());
        assertEquals(before.transactionSnapshot(),queries.detail(tester,original,Locale.ENGLISH).transactionSnapshot());
        verifiedSyntheticPolicy();
        assertFalse(queries.detail(tester,original,Locale.ENGLISH).allowedActions().requestReversal());
        error("TEST_CARD_NOT_ASSIGNED",()->reversals.create(tester,original,key(),new ReversalRequest("Old assignment")));
        cards.assign(admin,card,null);
        assertEquals(card,cards.list(admin,true,null,0,20,true).items().getFirst().id());
        assertNull(cards.get(admin,card).assignedTesterId());
    }

    @Test void assignmentIgnoresTransactionStateAndPreservesUnknownHistory() {
        UUID id=create(retail());
        assertEquals(other.id(),cards.assign(admin,card,other.id()).assignedTesterId());
        assertNull(cards.assign(admin,card,null).assignedTesterId());
        UUID token=lifecycle.claim(id).orElseThrow().dispatchToken();
        begin(id,token);
        lifecycle.timeout(id,START.plusSeconds(6));
        var before=queries.detail(tester,id,Locale.ENGLISH);
        assertEquals(tester.id(),cards.assign(admin,card,tester.id()).assignedTesterId());
        assertEquals(other.id(),cards.assign(admin,card,other.id()).assignedTesterId());
        var after=queries.detail(tester,id,Locale.ENGLISH);
        assertEquals("TIMED_OUT",after.deliveryStatus());
        assertEquals("UNKNOWN",after.businessOutcome());
        assertEquals("REQUIRED",after.reviewStatus());
        assertEquals(before.timeline(),after.timeline());
        assertEquals(before.transactionSnapshot(),after.transactionSnapshot());
    }

    @Test void concurrentAssignmentChecksOwnershipAtAcceptance() throws Exception {
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            var assign=pool.submit(()->{
                start.await();
                try {cards.assign(admin,card,other.id());return "ASSIGNED";}
                catch(ApiException error) {return error.code();}
            });
            var accept=pool.submit(()->{
                start.await();
                try {create(retail());return "ACCEPTED";}
                catch(ApiException error) {return error.code();}
            });
            start.countDown();
            String assigned=assign.get(15,TimeUnit.SECONDS),accepted=accept.get(15,TimeUnit.SECONDS);
            assertEquals("ASSIGNED",assigned);
            assertTrue(Set.of("TEST_CARD_NOT_ASSIGNED","ACCEPTED").contains(accepted));
            error("TEST_CARD_NOT_ASSIGNED",()->create(retail()));
        }
    }
}
