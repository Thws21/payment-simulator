package vn.acq.simulator.common.exception;

import vn.acq.simulator.auth.PasswordPolicy;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiErrors {
    public static Map<String,Object> body(String code, String message) {
        return Map.of("errorCode", code, "message", message, "timestamp", Instant.now().toString());
    }
    @ExceptionHandler(ApiException.class)
    ResponseEntity<?> known(ApiException ex) {
        return ResponseEntity.status(ex.status).body(body(ex.code, ex.getMessage()));
    }
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class, org.springframework.web.bind.MissingRequestHeaderException.class,
        org.springframework.web.bind.MissingServletRequestParameterException.class})
    ResponseEntity<?> invalid(Exception ex) {
        if (ex instanceof MethodArgumentNotValidException validation
            && validation.getBindingResult().getFieldError("password") != null) {
            return ResponseEntity.badRequest().body(body("INVALID_PASSWORD_FORMAT", PasswordPolicy.MESSAGE));
        }
        return ResponseEntity.badRequest().body(body("INVALID_REQUEST", "Dữ liệu yêu cầu không hợp lệ"));
    }
}
