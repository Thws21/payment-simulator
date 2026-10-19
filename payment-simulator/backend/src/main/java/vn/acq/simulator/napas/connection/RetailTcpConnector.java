package vn.acq.simulator.napas.connection;

import vn.acq.simulator.iso8583.codec.RetailIsoCodec;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class RetailTcpConnector {
    public static final class Failure extends Exception {
        public final boolean notSent;
        public final String code;
        Failure(boolean notSent,String code,Exception cause){super(code,cause);this.notSent=notSent;this.code=code;}
    }
    // Mỗi execution có một socket; không reconnect hoặc gửi lại khi chưa rõ kết quả.
    public Map<String,Object> exchange(Map<String,Object> settings,RetailIsoCodec.Message request,Runnable written) throws Failure {
        boolean writeStarted=false;
        try(Socket socket=new Socket()){
            int timeout=((Number)settings.get("timeoutMs")).intValue();
            socket.connect(new InetSocketAddress((String)settings.get("host"),((Number)settings.get("port")).intValue()),timeout);
            byte[] frame=RetailIsoCodec.pack(request);
            writeStarted=true;
            socket.getOutputStream().write(frame);
            socket.getOutputStream().flush();
            written.run();
            long deadline=System.nanoTime()+timeout*1_000_000L;
            String header=new String(read(socket,4,deadline),StandardCharsets.US_ASCII);
            if(!header.matches("[0-9]{4}"))throw new IOException("INVALID_FRAME");
            int length=Integer.parseInt(header);
            if(length<20 || length>4096)throw new IOException("INVALID_FRAME_LENGTH");
            var response=RetailIsoCodec.unpack(read(socket,length,deadline));
            RetailIsoCodec.validateResponse(request,response);
            String code=response.fields().get(39);
            var result=new java.util.LinkedHashMap<String,Object>(RetailIsoCodec.trace(response));
            result.put("responseCode",code);
            // Chỉ hai mã đã định nghĩa trong bài thử được kết luận; mã khác cần xem xét.
            result.put("businessOutcome","00".equals(code)?"APPROVED":"05".equals(code)?"DECLINED":"UNKNOWN");
            return result;
        } catch(Exception e){
            String code=!writeStarted?"TCP_CONNECT_FAILED":e instanceof SocketTimeoutException?"TCP_RESPONSE_TIMEOUT":
                e instanceof IllegalArgumentException?"TCP_INVALID_RESPONSE":"TCP_IO_UNCERTAIN";
            throw new Failure(!writeStarted,code,e);
        }
    }
    private byte[] read(Socket socket,int length,long deadline)throws IOException{
        byte[] result=new byte[length];int offset=0;
        while(offset<length){
            long left=(deadline-System.nanoTime())/1_000_000L;
            if(left<=0)throw new SocketTimeoutException();
            socket.setSoTimeout((int)Math.max(1,left));
            int count=socket.getInputStream().read(result,offset,length-offset);
            if(count<0)throw new EOFException();
            offset+=count;
        }
        return result;
    }
}
