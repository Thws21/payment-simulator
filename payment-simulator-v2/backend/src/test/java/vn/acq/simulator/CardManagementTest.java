package vn.acq.simulator;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.card.dto.TestCardRequest;
import vn.acq.simulator.common.api.ApiException;
import static org.junit.jupiter.api.Assertions.*;

class CardManagementTest extends CardDatabaseTest {
    @Test void sharedCardIsMaskedExceptExplicitAdminRevealAndDuplicateIncludesInactive() {
        var card=cards.create(admin,new TestCardRequest("Shared",PAN,EXPIRY,TRACK,null));
        cards.assign(admin,card.id(),tester.id());
        assertEquals("************0014",cards.get(tester,card.id()).maskedPan());
        var reveal=cards.reveal(admin,card.id());assertEquals(PAN,reveal.pan());assertEquals(TRACK,reveal.track2());
        assertFalse(reveal.toString().contains(PAN));
        assertEquals("ACCESS_DENIED",assertThrows(ApiException.class, () -> cards.reveal(tester,card.id())).code());
        cards.update(admin,card.id(),new TestCardRequest(null,null,null,null,false));
        assertEquals("TEST_CARD_ALREADY_EXISTS",assertThrows(ApiException.class, () -> cards.create(admin,new TestCardRequest("Duplicate",PAN,EXPIRY,TRACK,null))).code());
        assertEquals("TEST_CARD_NOT_FOUND",assertThrows(ApiException.class, () -> cards.get(tester,card.id())).code());
        String audit=jdbc.queryForObject("SELECT jsonb_agg(details)::text FROM events",String.class);
        assertFalse(audit.contains(PAN));assertFalse(audit.contains(TRACK));
    }
    @Test void dataReplacementIsBlockedByHistoryButNameAndActiveRemainEditable() {
        var card=cards.create(admin,new TestCardRequest("Shared",PAN,EXPIRY,TRACK,null));
        acceptWhileCardLocked(card.id(), () -> {});
        assertEquals("TEST_CARD_DATA_IN_USE",assertThrows(ApiException.class, () -> cards.update(admin,card.id(),new TestCardRequest(null,PAN,EXPIRY,TRACK,null))).code());
        assertEquals("Renamed",cards.update(admin,card.id(),new TestCardRequest("Renamed",null,null,null,true)).name());
        assertEquals("DEACTIVATED",cards.delete(admin,card.id()).deletionMode());
    }
    @Test void malformedOrMismatchedPayloadIsRejectedWithoutReturningRawData() {
        assertThrows(ApiException.class, () -> cards.create(admin,new TestCardRequest("Bad",PAN,EXPIRY,PAN+"=3012101000",null)));
        assertThrows(ApiException.class, () -> cards.create(admin,new TestCardRequest("Bad",PAN,"2913",TRACK,null)));
        var card=cards.create(admin,new TestCardRequest("Shared",PAN,EXPIRY,TRACK,null));
        assertThrows(ApiException.class, () -> cards.update(admin,card.id(),new TestCardRequest(null,PAN,null,null,null)));
        cards.update(admin,card.id(),new TestCardRequest(null,PAN,"3012",PAN+"=3012101000",null));
        assertEquals("3012",cards.reveal(admin,card.id()).expiryYymm());
    }
    @Test void corruptExistingPayloadAbortsUniquenessScan() {
        UUID id=UUID.randomUUID();jdbc.update("INSERT INTO test_cards(id,name,masked_pan,protected_payload,created_by) VALUES (?,'Corrupt','********1234',?,?)",id,new byte[]{1},admin.id());
        assertEquals("INTERNAL_ERROR",assertThrows(ApiException.class, () -> cards.create(admin,new TestCardRequest("New",PAN,EXPIRY,TRACK,null))).code());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM test_cards",Integer.class));
    }
}
