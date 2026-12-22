package vn.acq.simulator;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import vn.acq.simulator.common.api.ResponseCatalog;
import vn.acq.simulator.common.api.ApiResponseFactory;
import static org.junit.jupiter.api.Assertions.*;

class ResponseCatalogTest {
    @Test void translatesKnownCodesAndLoginReasonsWithVietnameseFallback() {
        var catalog = new ResponseCatalog();
        assertEquals(202, catalog.entry("TRANSACTION_ACCEPTED").status());
        assertEquals("Đã tiếp nhận giao dịch", catalog.message("TRANSACTION_ACCEPTED",null,Locale.forLanguageTag("fr")));
        assertEquals("Transaction accepted", catalog.message("TRANSACTION_ACCEPTED",null,Locale.ENGLISH));
        assertNotEquals(catalog.message("LOGIN_FAILED","ACCOUNT_LOCKED",Locale.ENGLISH),catalog.message("LOGIN_FAILED","INVALID_CREDENTIALS",Locale.ENGLISH));
        for(var entry:catalog.entries().values()) {
            assertTrue(entry.status()>=200 && entry.status()<=599);
            assertFalse(entry.vi().isBlank()); assertFalse(entry.en().isBlank());
        }
        assertThrows(IllegalArgumentException.class, () -> catalog.entry("UNDEFINED_CODE"));
    }
    @Test void rejectsIncompleteCatalogAtConstruction() {
        var resource=new ByteArrayResource("responses:\n  BROKEN:\n    status: 400\n    message:\n      vi: Loi\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThrows(IllegalStateException.class, () -> new ResponseCatalog(resource));
    }
    @Test void buildsUnifiedResponseWithNoStore() {
        var factory=new ApiResponseFactory(new ResponseCatalog());
        var response=factory.success("TRANSACTION_ACCEPTED",java.util.Map.of("transactionId","demo"),Locale.ENGLISH,"request-id");
        assertEquals(202,response.getStatusCode().value());
        assertEquals("no-store",response.getHeaders().getCacheControl());
        assertEquals("request-id",response.getBody().requestId());
        assertEquals("TRANSACTION_ACCEPTED",response.getBody().code());
        assertThrows(IllegalArgumentException.class, () -> factory.success("INVALID_REQUEST",null,Locale.ENGLISH,"id"));
    }
}
