package vn.acq.simulator;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.integration.iso8583.*;
import vn.acq.simulator.transaction.port.ValidatedResponse.Outcome;

class ResponseCodeCatalogTest {
    @Test void completeSpecCatalogPreservesAliasesAndMtiApplicability() {
        var catalog=new NapasResponseCodeCatalog();
        assertEquals(61,catalog.entries().size());assertEquals(38,catalog.mainRowCount());assertEquals(28,catalog.compatibilityRowCount());
        assertEquals(35,catalog.entries().stream().filter(e->e.applicableMtis().contains("0210")).count());
        for(var e:catalog.entries()) {
            assertFalse(e.description().isBlank());assertFalse(e.source().isBlank());
            assertEquals(e.applicableMtis().contains("0210")?(e.code().equals("00")?Outcome.APPROVED:Outcome.DECLINED):Outcome.UNKNOWN,catalog.resolve("0210",e.code()).outcome());
            assertEquals(e.code().equals("00")?Outcome.ACKNOWLEDGED:e.code().equals("94")?Outcome.REJECTED:Outcome.UNKNOWN,catalog.resolve("0430",e.code()).outcome());
        }
        assertEquals("Thẻ chưa kích hoạt/không khả dụng",catalog.resolve("0210","21").description());
        assertTrue(catalog.entry("21").aliases().stream().anyMatch(a->a.description().contains("đích")));
        assertEquals(Outcome.UNKNOWN,catalog.resolve("0210","98").outcome());assertEquals(Outcome.UNKNOWN,catalog.resolve("0810","00").outcome());
        assertEquals(Outcome.UNKNOWN,catalog.resolve("0210","97").outcome());
        assertEquals(Outcome.DECLINED,catalog.resolve("0210","68").outcome());assertEquals(Outcome.DECLINED,catalog.resolve("0210","91").outcome());
    }
}
