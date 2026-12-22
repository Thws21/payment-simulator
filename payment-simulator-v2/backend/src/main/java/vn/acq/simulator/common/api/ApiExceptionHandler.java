package vn.acq.simulator.common.api;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ApiExceptionHandler.class);
    private final ApiResponseFactory responses;
    public ApiExceptionHandler(ApiResponseFactory responses) { this.responses=responses; }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Void>> domain(ApiException exception,HttpServletRequest request) {
        return responses.error(exception.code(),exception.reasonCode(),RequestIdFilter.locale(request),RequestIdFilter.requestId(request),null,exception.details());
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> validation(MethodArgumentNotValidException exception,HttpServletRequest request) {
        return error("INVALID_REQUEST",request,exception.getBindingResult().getFieldErrors().stream().map(e -> e.getField()).toList());
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MissingServletRequestParameterException.class,MethodArgumentTypeMismatchException.class,
        org.springframework.web.bind.MissingRequestHeaderException.class})
    public ResponseEntity<ApiResponse<Void>> invalid(Exception exception,HttpServletRequest request) { return error("INVALID_REQUEST",request,null); }
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> method(Exception exception,HttpServletRequest request) { return error("METHOD_NOT_ALLOWED",request,null); }
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> media(Exception exception,HttpServletRequest request) { return error("UNSUPPORTED_MEDIA_TYPE",request,null); }
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> missing(Exception exception,HttpServletRequest request) { return error("RESOURCE_NOT_FOUND",request,null); }
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> denied(Exception exception,HttpServletRequest request) { return error("ACCESS_DENIED",request,null); }
    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> unauthenticated(Exception exception,HttpServletRequest request) { return error("AUTHENTICATION_REQUIRED",request,null); }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> unexpected(Exception exception,HttpServletRequest request) {
        LOG.error("API failure requestId={} type={}",RequestIdFilter.requestId(request),exception.getClass().getSimpleName());
        return error("INTERNAL_ERROR",request,null);
    }
    private ResponseEntity<ApiResponse<Void>> error(String code,HttpServletRequest request,List<String> fields) {
        return responses.error(code,null,RequestIdFilter.locale(request),RequestIdFilter.requestId(request),fields,null);
    }
}
