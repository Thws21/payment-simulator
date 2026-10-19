package vn.acq.simulator.common.exception;



// Mã lỗi ổn định giúp frontend phân biệt xung đột, dữ liệu sai và thiếu quyền.
public class ApiException extends RuntimeException {
    public final int status;
    public final String code;
    public ApiException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}
