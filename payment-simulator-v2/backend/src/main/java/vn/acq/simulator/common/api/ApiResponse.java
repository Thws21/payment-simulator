package vn.acq.simulator.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;

public record ApiResponse<T>(String code,
        @JsonInclude(JsonInclude.Include.NON_NULL) String reasonCode,
        String message, T data,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<FieldError> fieldErrors,
        @JsonInclude(JsonInclude.Include.NON_NULL) ErrorDetails details,
        String requestId) {
    public record FieldError(String field, String message) {}
    /** Chỉ dữ liệu đã qua kiểm tra quyền được đưa vào details. */
    public record ErrorDetails(UUID reversalTransactionId) {}
}
