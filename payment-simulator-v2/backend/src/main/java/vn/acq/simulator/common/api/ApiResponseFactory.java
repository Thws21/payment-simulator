package vn.acq.simulator.common.api;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class ApiResponseFactory {
    private static final Set<String> SAFE_FIELDS=Set.of("username","displayName","password","newPassword","mid","name","mcc","location","terminalType","tid","merchantId","operatorName","acceptorId","active","pan","expiryYymm","track2","transactionType","terminalId","testCardId","testerId","amountMinor","cashOutcome","reason","action","note","page","size","status","keyword","purpose","from","to","deliveryStatus","idempotencyKey");
    private final ResponseCatalog catalog;
    public ApiResponseFactory(ResponseCatalog catalog) { this.catalog=catalog; }

    public <T> ResponseEntity<ApiResponse<T>> success(String code,T data,Locale locale,String requestId) {
        var entry=catalog.entry(code);
        if(entry.status()>=400) throw new IllegalArgumentException("Success requires success code");
        return ResponseEntity.status(entry.status()).header("Cache-Control","no-store").varyBy("Accept-Language")
            .body(new ApiResponse<>(code,null,catalog.message(code,null,locale),data,null,null,requestId));
    }
    public ResponseEntity<ApiResponse<Void>> error(String code,String reason,Locale locale,String requestId,
            List<String> invalidFields,ApiResponse.ErrorDetails details) {
        var entry=catalog.entry(code);
        if(entry.status()<400) throw new IllegalArgumentException("Error requires error code");
        List<ApiResponse.FieldError> fields=invalidFields==null?null:invalidFields.stream()
            .map(field -> SAFE_FIELDS.contains(field)?field:"request").distinct().sorted()
            .map(field -> new ApiResponse.FieldError(field,catalog.invalidFieldMessage(locale))).toList();
        return ResponseEntity.status(entry.status()).header("Cache-Control","no-store").varyBy("Accept-Language")
            .body(new ApiResponse<>(code,reason,catalog.message(code,reason,locale),null,fields,details,requestId));
    }
}
