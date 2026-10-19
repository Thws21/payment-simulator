package vn.acq.simulator;

import vn.acq.simulator.iso8583.codec.RetailIsoCodec;
import vn.acq.simulator.napas.connection.RetailTcpConnector;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RetailTcpConnectorTest {
    final RetailTcpConnector connector=new RetailTcpConnector();
    final RetailIsoCodec.Message request=RetailIsoCodec.request(150000,123);

    @Test void amountUsesWireDecimalsWithoutChangingDatabaseUnits(){
        assertThat(request.fields().get(4)).isEqualTo("000015000000");
        assertThatThrownBy(()->RetailIsoCodec.request(10_000_000_000L,1)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void readsFragmentedApprovedDeclinedAndUnknownResponses()throws Exception{
        for(String code:List.of("00","05","91")){
            var response=new TreeMap<>(request.fields());response.put(39,code);
            var frame=RetailIsoCodec.pack(new RetailIsoCodec.Message("0210",response));
            var result=exchange(frame,0);
            assertThat(result.get("businessOutcome")).isEqualTo(code.equals("00")?"APPROVED":code.equals("05")?"DECLINED":"UNKNOWN");
        }
    }
    @Test void wrongCorrelationNeverApproves()throws Exception{
        var fields=new TreeMap<>(request.fields());fields.put(39,"00");fields.put(37,"999999999999");
        assertThatThrownBy(()->exchange(RetailIsoCodec.pack(new RetailIsoCodec.Message("0210",fields)),0))
            .isInstanceOfSatisfying(RetailTcpConnector.Failure.class,e->{
                assertThat(e.notSent).isFalse();assertThat(e.code).isEqualTo("TCP_INVALID_RESPONSE");
            });
    }
    @Test void timeoutAfterWriteIsUncertain()throws Exception{
        assertThatThrownBy(()->exchange(null,400))
            .isInstanceOfSatisfying(RetailTcpConnector.Failure.class,e->{
                assertThat(e.notSent).isFalse();assertThat(e.code).isEqualTo("TCP_RESPONSE_TIMEOUT");
            });
    }
    @Test void invalidOrTruncatedFrameNeverApproves()throws Exception{
        for(byte[] wire:List.of("ABCD".getBytes(),"0020short".getBytes())){
            assertThatThrownBy(()->exchange(wire,0)).isInstanceOfSatisfying(RetailTcpConnector.Failure.class,
                e->assertThat(e.notSent).isFalse());
        }
    }
    @Test void refusedConnectionIsNotSent()throws Exception{
        int port;
        try(var server=new ServerSocket(0)){port=server.getLocalPort();}
        assertThatThrownBy(()->connector.exchange(settings(port),request,()->{}))
            .isInstanceOfSatisfying(RetailTcpConnector.Failure.class,e->assertThat(e.notSent).isTrue());
    }
    Map<String,Object> settings(int port){return Map.of("host","127.0.0.1","port",port,"timeoutMs",200);}
    Map<String,Object> exchange(byte[] response,int delay)throws Exception{
        try(var server=new ServerSocket(0);var executor=Executors.newSingleThreadExecutor()){
            var future=executor.submit(()->{
                try(var socket=server.accept()){
                    socket.setSoTimeout(2000);
                    int length=Integer.parseInt(new String(socket.getInputStream().readNBytes(4)));
                    assertThat(socket.getInputStream().readNBytes(length)).hasSize(length);
                    Thread.sleep(delay);
                    // Cố ý tách frame thành từng byte để kiểm tra TCP không giữ ranh giới bản tin.
                    if(response!=null)for(byte value:response){socket.getOutputStream().write(value);socket.getOutputStream().flush();}
                }
                return null;
            });
            try{return connector.exchange(settings(server.getLocalPort()),request,()->{});}
            finally {future.get(3,TimeUnit.SECONDS);}
        }
    }
}
