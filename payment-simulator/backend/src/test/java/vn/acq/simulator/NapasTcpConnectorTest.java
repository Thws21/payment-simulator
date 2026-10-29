package vn.acq.simulator;

import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.napas.connection.NapasTcpConnector;
import vn.acq.simulator.transaction.port.RetailTransport;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class NapasTcpConnectorTest {
    final NapasTcpConnector connector=new NapasTcpConnector();
    Map<String,Object> settings(int port){return Map.of("host","127.0.0.1","port",port,"timeoutMs",200,"requiresPin",false,"requiresMac",false);}
    @Test void approvedDeclinedUnknownAndNoSensitiveTrace()throws Exception{
        for(String code:List.of("00","05","91")){
            var response=NapasCodecTest.message(NapasCodecTest.vectors().get(1));var fields=new TreeMap<>(response.fields());
            fields.put(39,new IsoMessage.Text(code));if(!"00".equals(code)){fields.remove(38);fields.put(102,new IsoMessage.Text("0"));}
            var result=exchange(new NapasCodec().encodeFrame(new IsoMessage("0210",fields,true)),0);
            assertThat(result.get("businessOutcome")).isEqualTo("00".equals(code)?"APPROVED":"05".equals(code)?"DECLINED":"UNKNOWN");
            assertThat(result.toString()).doesNotContain("9999990000000014","9999990000000001");
        }
    }
    @Test void invalidMissingEchoAndTimeoutAreUncertain()throws Exception{
        var response=NapasCodecTest.message(NapasCodecTest.vectors().get(1));
        for(int n:new int[]{5,9,15,38,50,63,102}){
            var fields=new TreeMap<>(response.fields());fields.remove(n);
            assertThatThrownBy(()->exchange(new NapasCodec().encodeFrame(new IsoMessage("0210",fields,true)),0))
                .isInstanceOfSatisfying(RetailTransport.Failure.class,e->{assertThat(e.notSent).isFalse();assertThat(e.code).isEqualTo("NAPAS_INVALID_RESPONSE");});
        }
        var fields=new TreeMap<>(response.fields());fields.put(37,new IsoMessage.Text("999999999999"));
        assertThatThrownBy(()->exchange(new NapasCodec().encodeFrame(new IsoMessage("0210",fields,true)),0)).isInstanceOf(RetailTransport.Failure.class);
        assertThatThrownBy(()->exchange(null,400)).isInstanceOfSatisfying(RetailTransport.Failure.class,e->{assertThat(e.notSent).isFalse();assertThat(e.code).isEqualTo("TCP_RESPONSE_TIMEOUT");});
        assertThatThrownBy(()->exchange("0020short".getBytes(),0)).isInstanceOfSatisfying(RetailTransport.Failure.class,e->assertThat(e.notSent).isFalse());
    }
    @Test void refusedConnectionAndSecurityProviderFailBeforeWrite()throws Exception{
        int port;try(var server=new ServerSocket(0)){port=server.getLocalPort();}
        var request=NapasCodecTest.message(NapasCodecTest.vectors().get(0));
        assertThatThrownBy(()->connector.exchange(settings(port),request,()->{})).isInstanceOfSatisfying(RetailTransport.Failure.class,e->assertThat(e.notSent).isTrue());
        var secured=new HashMap<>(settings(port));secured.put("requiresMac",true);
        assertThatThrownBy(()->connector.exchange(secured,request,()->{throw new AssertionError("must not write");})).isInstanceOfSatisfying(RetailTransport.Failure.class,e->assertThat(e.notSent).isTrue());
    }
    private Map<String,Object> exchange(byte[] wire,int delay)throws Exception{
        var request=NapasCodecTest.message(NapasCodecTest.vectors().get(0));
        try(var server=new ServerSocket(0);var executor=Executors.newSingleThreadExecutor()){
            var future=executor.submit(()->{try(var socket=server.accept()){
                socket.setSoTimeout(2000);assertThat(new NapasCodec().decodeBody(IsoFraming.readBody(socket.getInputStream()))).isEqualTo(request);
                Thread.sleep(delay);
                if(wire!=null){try{for(byte b:wire){socket.getOutputStream().write(b);socket.getOutputStream().flush();}}catch(java.io.IOException ignored){/* Client đã đóng khi phát hiện response lỗi. */}}
            }return null;});
            try{return connector.exchange(settings(server.getLocalPort()),request,()->{});}finally{future.get(3,TimeUnit.SECONDS);}
        }
    }
}
