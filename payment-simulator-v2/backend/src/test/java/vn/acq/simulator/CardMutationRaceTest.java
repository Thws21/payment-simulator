package vn.acq.simulator;

import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.card.dto.TestCardRequest;
import vn.acq.simulator.common.api.ApiException;
import static org.junit.jupiter.api.Assertions.*;

class CardMutationRaceTest extends CardDatabaseTest {
    @Test void onlyOneConcurrentCreateForSamePanCommits() throws Exception {
        try(var workers=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            Callable<String> create=() -> { start.await();try { cards.create(admin,new TestCardRequest("Shared",PAN,EXPIRY,TRACK,null));return "CREATED"; } catch(ApiException error) { return error.code(); } };
            var first=workers.submit(create);var second=workers.submit(create);start.countDown();
            assertEquals(java.util.Set.of("CREATED","TEST_CARD_ALREADY_EXISTS"),java.util.Set.of(first.get(5,TimeUnit.SECONDS),second.get(5,TimeUnit.SECONDS)));
        }
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM test_cards",Integer.class));
    }
    @Test void cardLockPreventsReplacementPassingDuringTransactionAcceptance() throws Exception {
        var card=cards.create(admin,new TestCardRequest("Shared",PAN,EXPIRY,TRACK,null));
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var attempted=new CountDownLatch(1);
        try(var workers=Executors.newFixedThreadPool(2)) {
            var accept=workers.submit(() -> acceptWhileCardLocked(card.id(), () -> {
                locked.countDown();try { assertTrue(release.await(5,TimeUnit.SECONDS)); } catch(InterruptedException e) { throw new IllegalStateException(e); }
            }));
            assertTrue(locked.await(5,TimeUnit.SECONDS));
            var edit=workers.submit(() -> { attempted.countDown();return assertThrows(ApiException.class, () -> cards.update(admin,card.id(),new TestCardRequest(null,PAN,EXPIRY,TRACK,null))).code(); });
            assertTrue(attempted.await(5,TimeUnit.SECONDS));release.countDown();accept.get(5,TimeUnit.SECONDS);
            assertEquals("TEST_CARD_DATA_IN_USE",edit.get(5,TimeUnit.SECONDS));
        } finally { release.countDown(); }
    }
}
