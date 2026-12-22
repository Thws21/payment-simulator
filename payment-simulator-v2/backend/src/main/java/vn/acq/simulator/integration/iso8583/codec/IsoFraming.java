package vn.acq.simulator.integration.iso8583.codec;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class IsoFraming {
    public static byte[] encode(byte[] body){
        if(body.length<20||body.length>9999)throw new CodecException("FRAME_LENGTH",0,0);
        byte[] frame=new byte[body.length+4];
        System.arraycopy(String.format(Locale.ROOT,"%04d",body.length).getBytes(StandardCharsets.US_ASCII),0,frame,0,4);
        System.arraycopy(body,0,frame,4,body.length);return frame;
    }
    public static int length(byte[] header){
        if(header.length!=4)throw new CodecException("FRAME_HEADER",0,0);
        int n=0;for(int i=0;i<4;i++){if(header[i]<'0'||header[i]>'9')throw new CodecException("FRAME_HEADER",0,i);n=n*10+header[i]-'0';}
        if(n<20)throw new CodecException("FRAME_LENGTH",0,0);return n;
    }
    public static byte[] decode(byte[] frame){
        if(frame.length<4)throw new CodecException("TRUNCATED",0,0);
        int size=length(Arrays.copyOf(frame,4));
        if(frame.length!=size+4)throw new CodecException("FRAME_LENGTH",0,4);
        return Arrays.copyOfRange(frame,4,frame.length);
    }
    // Đọc đúng một frame; phần còn lại vẫn thuộc stream để xử lý frame tiếp theo.
    public static byte[] readBody(InputStream in)throws IOException{
        byte[] header=in.readNBytes(4);if(header.length!=4)throw new EOFException("FRAME_HEADER_TRUNCATED");
        int size=length(header);byte[] body=in.readNBytes(size);
        if(body.length!=size)throw new EOFException("FRAME_BODY_TRUNCATED");return body;
    }
    private IsoFraming(){}
}
