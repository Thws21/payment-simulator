package vn.acq.simulator.integration.iso8583;

import com.fasterxml.jackson.databind.*;
import java.security.*;
import java.util.*;
import vn.acq.simulator.integration.iso8583.dto.NormalizedResponse;

public final class ResponseFingerprint {
    private static final ObjectMapper JSON=new ObjectMapper().findAndRegisterModules()
        .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private ResponseFingerprint() {}
    public static String of(NormalizedResponse response) {
        try {
            var fields=new TreeMap<String,String>(Comparator.comparingInt(Integer::parseInt));
            // Giữ bằng chứng DE48/54 cả khi parser báo INVALID, tránh gộp payload lỗi khác nhau.
            // PAN/track/security không tham gia hash; số dư sổ cái không vào resultData.
            Set<String> excluded=Set.of("2","14","35","36","45","52","53","55","64","128");
            response.fields().forEach((k,v)-> { if(!excluded.contains(k))fields.put(k,v); });
            var canonical=new TreeMap<String,Object>();canonical.put("version",1);canonical.put("mti",response.mti());
            canonical.put("responseCode",response.responseCode());canonical.put("outcome",response.outcome());canonical.put("fields",fields);canonical.put("inquiry",response.inquiry());
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(canonical)));
        } catch(Exception failed) { throw new IllegalArgumentException("RESPONSE_FINGERPRINT_INVALID"); }
    }
}
