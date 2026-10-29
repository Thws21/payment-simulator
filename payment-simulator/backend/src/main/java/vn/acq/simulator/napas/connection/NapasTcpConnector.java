package vn.acq.simulator.napas.connection;

import java.net.*;
import java.io.*;
import java.util.*;
import org.springframework.stereotype.Component;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.retail.NapasRetailProfile;
import vn.acq.simulator.transaction.port.RetailTransport;

@Component
public class NapasTcpConnector {
    public Map<String,Object> exchange(Map<String,Object> settings,IsoMessage request,Runnable written)throws RetailTransport.Failure{
        boolean writeStarted=false;
        try{
            NapasRetailProfile.security(settings);NapasRetailProfile.validateRequest(request);
            byte[] frame=new NapasCodec().encodeFrame(request);
            int timeout=((Number)settings.get("timeoutMs")).intValue();
            try(Socket socket=new Socket()){
                socket.connect(new InetSocketAddress((String)settings.get("host"),((Number)settings.get("port")).intValue()),timeout);
                // Frame Retail nhỏ, một lần ghi. Không gửi lại khi write/response chưa rõ kết quả.
                writeStarted=true;socket.getOutputStream().write(frame);socket.getOutputStream().flush();written.run();
                long deadline=System.nanoTime()+timeout*1_000_000L;
                byte[] header=read(socket,4,deadline);byte[] body=read(socket,IsoFraming.length(header),deadline);
                var response=new NapasCodec().decodeBody(body);NapasRetailProfile.validateResponse(request,response);
                var result=new LinkedHashMap<String,Object>(IsoRedactor.trace(response));String code=response.text(39);
                result.put("responseCode",code);result.put("businessOutcome","00".equals(code)?"APPROVED":"05".equals(code)?"DECLINED":"UNKNOWN");return result;
            }
        }catch(Exception e){
            String code=!writeStarted?"NAPAS_NOT_SENT":e instanceof SocketTimeoutException?"TCP_RESPONSE_TIMEOUT":e instanceof CodecException?"NAPAS_INVALID_RESPONSE":"TCP_IO_UNCERTAIN";
            // Không giữ cause có thể chứa dữ liệu từ provider hoặc parser bên ngoài.
            throw new RetailTransport.Failure(!writeStarted,code,null);
        }
    }
    private byte[] read(Socket socket,int size,long deadline)throws IOException{
        byte[] bytes=new byte[size];int p=0;
        while(p<size){long remaining=(deadline-System.nanoTime())/1_000_000L;
            if(remaining<=0)throw new SocketTimeoutException();socket.setSoTimeout((int)Math.max(1,remaining));
            int n=socket.getInputStream().read(bytes,p,size-p);if(n<0)throw new EOFException();p+=n;}
        return bytes;
    }
}
