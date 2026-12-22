package vn.acq.simulator;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.journal.service.SafeIsoFields;
class InboundPrivacyTest {
    @Test void unsupportedTrackVariantsAndSecurityDataCannotLeakThroughInvalidOrUnmatchedJournal() {
        var safe=SafeIsoFields.redact(Map.of("2",NapasV2ProfileTest.CARD.pan(),"35",NapasV2ProfileTest.CARD.track2(),"36",NapasV2ProfileTest.CARD.track2(),"45",NapasV2ProfileTest.CARD.pan(),"53","1234567890123456","39","00","23","001"));
        assertFalse(safe.toString().contains(NapasV2ProfileTest.CARD.pan()));assertFalse(safe.toString().contains(NapasV2ProfileTest.CARD.track2()));
        for(String field:List.of("35","36","45"))assertEquals("[REDACTED]",safe.get(field));
        assertFalse(safe.containsKey("53"));assertEquals("00",safe.get("39"));assertEquals("001",safe.get("23"));assertEquals(safe,SafeIsoFields.redact(safe));
    }
}
