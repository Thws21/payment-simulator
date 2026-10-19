package vn.acq.simulator.napas;

import java.util.*;
import org.springframework.stereotype.Component;
import vn.acq.simulator.iso8583.codec.RetailIsoCodec;
import vn.acq.simulator.napas.connection.RetailTcpConnector;
import vn.acq.simulator.napas.mock.MockWay4Connector;
import vn.acq.simulator.transaction.port.RetailTransport;

@Component
public class RetailTransportRouter implements RetailTransport {
    private final MockWay4Connector mock;
    private final RetailTcpConnector tcp;
    public RetailTransportRouter(MockWay4Connector mock,RetailTcpConnector tcp){this.mock=mock;this.tcp=tcp;}

    public Map<String,Object> prepare(Map<String,Object> settings,long amount,String currency,long reference){
        return switch(settings.get("connector").toString()){
            case "ISO8583_TCP_LAB" -> RetailIsoCodec.trace(RetailIsoCodec.request(amount,reference));
            case "MOCK_JSON" -> Map.of("protocol","MOCK_JSON","transactionType","RETAIL","amountMinor",Long.toString(amount),"currency",currency);
            default -> throw new IllegalArgumentException("UNSUPPORTED_CONNECTOR");
        };
    }
    public Map<String,Object> exchange(Map<String,Object> settings,Map<String,Object> prepared,Runnable written)throws Failure{
        if("MOCK_JSON".equals(settings.get("connector")))return mock.approveRetail();
        if(!"ISO8583_TCP_LAB".equals(settings.get("connector")))throw new IllegalArgumentException("UNSUPPORTED_CONNECTOR");
        var fields=new TreeMap<Integer,String>();
        ((Map<?,?>)prepared.get("fields")).forEach((key,value)->fields.put(Integer.parseInt(key.toString()),value.toString()));
        try {return tcp.exchange(settings,new RetailIsoCodec.Message("0200",fields),written);}
        catch(RetailTcpConnector.Failure error){throw new Failure(error.notSent,error.code,error);}
    }
}
