package vn.acq.simulator.integration.napas.transport;

import java.nio.ByteBuffer;
import java.util.*;
import vn.acq.simulator.integration.iso8583.codec.IsoFraming;

/** ASCII4, độ dài không gồm prefix; giữ prefix hợp lệ nếu header kế tiếp hỏng. */
public final class FrameDecoder {
    private final int limit;
    private final byte[] header=new byte[4];
    private int headerBytes,bodyBytes;
    private byte[] body;
    private IllegalArgumentException failure;
    public FrameDecoder(int limit) { if(limit<20 || limit>9995) throw new IllegalArgumentException("FRAME_LIMIT");this.limit=limit; }
    public static byte[] frame(byte[] body,int limit) {
        if(body.length<20 || body.length>limit || limit>9995) throw new IllegalArgumentException("FRAME_LENGTH");
        return IsoFraming.encode(body);
    }
    public List<byte[]> feed(ByteBuffer input) {
        if(failure!=null) throw new IllegalArgumentException("FRAME_DECODER_FAILED");var frames=new ArrayList<byte[]>();
        try {
            while(input.hasRemaining()) {
                if(body==null) {
                    int count=Math.min(input.remaining(),4-headerBytes);input.get(header,headerBytes,count);headerBytes+=count;if(headerBytes<4) continue;
                    int length=IsoFraming.length(header);if(length>limit) throw new IllegalArgumentException("FRAME_LENGTH");body=new byte[length];
                }
                int count=Math.min(input.remaining(),body.length-bodyBytes);input.get(body,bodyBytes,count);bodyBytes+=count;
                if(bodyBytes==body.length) { frames.add(body);body=null;bodyBytes=0;headerBytes=0; }
            }
        } catch(IllegalArgumentException invalid) { failure=invalid;body=null;if(frames.isEmpty()) throw invalid; }
        return frames;
    }
    public void throwIfFailed() { if(failure!=null) throw failure; }
    public boolean hasPendingFrame() { return headerBytes!=0; }
}
