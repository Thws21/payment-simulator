package vn.acq.simulator.common.api;

public class ApiException extends RuntimeException {
    private final String code;
    private final String reasonCode;
    private final ApiResponse.ErrorDetails details;
    public ApiException(String code) { this(code,null,null); }
    public ApiException(String code,String reasonCode) { this(code,reasonCode,null); }
    public ApiException(String code,String reasonCode,ApiResponse.ErrorDetails details) {
        super(code); this.code=code; this.reasonCode=reasonCode; this.details=details;
    }
    public String code() { return code; }
    public String reasonCode() { return reasonCode; }
    public ApiResponse.ErrorDetails details() { return details; }
}
