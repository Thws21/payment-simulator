package vn.acq.simulator.integration.iso8583.codec;

// Chỉ mang vị trí lỗi; tuyệt đối không giữ giá trị trường nhạy cảm hoặc cause từ parser.
public final class CodecException extends IllegalArgumentException {
    public final String code;
    public final int field;
    public final int offset;
    public CodecException(String code,int field,int offset) {
        super(code+" DE="+field+" offset="+offset);
        this.code=code;this.field=field;this.offset=offset;
    }
}
