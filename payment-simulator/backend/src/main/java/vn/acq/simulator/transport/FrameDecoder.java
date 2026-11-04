package vn.acq.simulator.transport;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import vn.acq.simulator.iso8583.CodecException;
import vn.acq.simulator.iso8583.IsoFraming;

/** Decoder tăng dần cho framing ASCII4 của lab; không xác nhận dialect ngoài hệ thống. */
public final class FrameDecoder {
    private final int maxFrameBytes;
    private final byte[] header=new byte[4];
    private int headerBytes;
    private byte[] body;
    private int bodyBytes;
    private CodecException failure;

    public FrameDecoder(int maxFrameBytes){
        if(maxFrameBytes<20||maxFrameBytes>9999)throw new IllegalArgumentException("INVALID_FRAME_LIMIT");
        this.maxFrameBytes=maxFrameBytes;
    }
    /** Caller giao các frame trả về rồi gọi throwIfFailed để báo lỗi ở phần đuôi cùng lượt đọc. */
    public List<byte[]> feed(ByteBuffer input){
        if(failure!=null)throw new CodecException("FRAME_DECODER_FAILED",0,0);
        var frames=new ArrayList<byte[]>();
        try{
            while(input.hasRemaining()){
                if(body==null){
                    int count=Math.min(input.remaining(),4-headerBytes);
                    input.get(header,headerBytes,count);headerBytes+=count;
                    if(headerBytes<4)continue;
                    int length=IsoFraming.length(header);
                    if(length>maxFrameBytes)throw new CodecException("FRAME_LENGTH",0,0);
                    // Chỉ cấp phát sau khi đã kiểm tra giới hạn từ header.
                    body=new byte[length];
                }
                int count=Math.min(input.remaining(),body.length-bodyBytes);
                input.get(body,bodyBytes,count);bodyBytes+=count;
                if(bodyBytes==body.length){
                    frames.add(body);body=null;bodyBytes=0;headerBytes=0;
                }
            }
            return frames;
        }catch(CodecException invalid){
            failure=invalid;body=null;
            // Không làm mất prefix hợp lệ chỉ vì header kế tiếp đến trong cùng TCP read.
            if(frames.isEmpty())throw invalid;
            return frames;
        }
    }
    public void throwIfFailed(){if(failure!=null)throw failure;}
    public boolean hasPendingFrame(){return headerBytes!=0;}
}
