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
    private final vn.acq.simulator.transaction.port.CardWireSource cards;
    private final vn.acq.simulator.napas.connection.NapasTcpConnector napas;
    private final vn.acq.simulator.napas.connection.PersistentNapasConnection persistent;
    private final NapasCorrelation correlation;
    private final org.springframework.jdbc.core.JdbcTemplate db;
    public RetailTransportRouter(MockWay4Connector mock,RetailTcpConnector tcp,vn.acq.simulator.transaction.port.CardWireSource cards,
        vn.acq.simulator.napas.connection.NapasTcpConnector napas,
        vn.acq.simulator.napas.connection.PersistentNapasConnection persistent,NapasCorrelation correlation,org.springframework.jdbc.core.JdbcTemplate db){
        this.mock=mock;this.tcp=tcp;this.cards=cards;this.napas=napas;this.persistent=persistent;this.correlation=correlation;this.db=db;
    }

    @Override public void connect(UUID version,Map<String,Object> settings,Receiver receiver){
        persistent.register(version,settings,(body,received)->{
            vn.acq.simulator.iso8583.IsoMessage message;
            try{message=new vn.acq.simulator.iso8583.NapasCodec().decodeBody(body);}catch(Exception e){message=null;}
            final var decoded=message;
            receiver.receive(version,new Incoming(){
                public String correlationKey(){return decoded==null?null:correlation.key(decoded);}
                public java.time.Instant receivedAt(){return received;}
                public Map<String,Object> trace(){if(decoded==null)return Map.of("errorCode","INVALID_FRAME_BODY");var trace=new LinkedHashMap<String,Object>(vn.acq.simulator.iso8583.IsoRedactor.trace(decoded));trace.put("protocol",settings.get("connector"));return trace;}
                public Map<String,Object> validate(Map<String,Object> prepared){return correlation.validate(prepared,decoded);}
            });
        },()->receiver.disconnected(version));
    }
    @Override public void send(UUID version,Map<String,Object> settings,Map<String,Object> prepared,Runnable starting,Runnable written)throws Failure{
        byte[] frame;
        try{frame=new vn.acq.simulator.iso8583.NapasCodec().encodeFrame(build(settings,(Map<String,Object>)prepared.get("context")));}
        catch(Exception e){throw new Failure(true,"NAPAS_PREPARATION_FAILED",null);}
        persistent.send(version,frame,starting,written);
    }

    @Override public Map<String,Object> prepareExecution(Map<String,Object> settings,Map<String,Object> execution,Map<String,Object> snapshot,long reference,java.time.Instant instant){
        if("MOCK_JSON".equals(settings.get("connector"))){
            var result=new LinkedHashMap<String,Object>();result.put("protocol","MOCK_JSON");
            result.put("transactionType",execution.get("transaction_type"));result.put("currency",execution.get("currency"));
            if(execution.get("amount_minor")!=null)result.put("amountMinor",execution.get("amount_minor").toString());
            result.put("scenario",((Map<?,?>)snapshot.getOrDefault("simulation",Map.of())).getOrDefault("scenario",null));
            return result;
        }
        if(!"NAPAS_RETAIL_V1".equals(settings.get("connector"))&&!AcqIsoLabProfile.NAME.equals(settings.get("connector")))return RetailTransport.super.prepareExecution(settings,execution,snapshot,reference,instant);
        var context=new LinkedHashMap<String,Object>();context.put("executionId",execution.get("id").toString());
        context.put("type",execution.get("transaction_type"));context.put("amount",execution.get("amount_minor")==null?0:execution.get("amount_minor"));
        if(execution.get("original_execution_id")!=null){
            var row=db.queryForMap("SELECT correlation_data FROM transaction_executions WHERE id=?",execution.get("original_execution_id"));
            try{context.put("original",new com.fasterxml.jackson.databind.ObjectMapper().readValue(row.get("correlation_data").toString(),Map.class));}
            catch(Exception e){throw new IllegalStateException("ORIGINAL_CONTEXT_UNAVAILABLE");}
        }context.put("reference",reference);context.put("instant",instant.toString());
        context.put("snapshot",snapshot);
        var request=build(settings,context);
        // Chỉ lưu reference và dữ liệu công khai; request rõ được dựng từ nguồn mã hóa, không từ trace.
        var trace=new LinkedHashMap<String,Object>(vn.acq.simulator.iso8583.IsoRedactor.trace(request));
        if(AcqIsoLabProfile.NAME.equals(settings.get("connector")))trace.put("protocol",AcqIsoLabProfile.NAME);
        return Map.of("context",context,"trace",trace,"verification",correlation.prepare(request,AcqIsoLabProfile.NAME.equals(settings.get("connector"))));
    }
    @SuppressWarnings("unchecked")
    private vn.acq.simulator.iso8583.IsoMessage build(Map<String,Object> settings,Map<String,Object> context){
        if(AcqIsoLabProfile.NAME.equals(settings.get("connector"))){
            var original=(Map<String,Object>)context.get("original");
            var message=AcqIsoLabProfile.request(settings,(Map<String,Object>)context.get("snapshot"),cards.forExecution(UUID.fromString(context.get("executionId").toString())),
                context.get("type").toString(),((Number)context.get("amount")).longValue(),((Number)context.get("reference")).longValue(),java.time.Instant.parse(context.get("instant").toString()),
                original==null?null:build(settings,(Map<String,Object>)original.get("context")));
            return message;
        }
        return vn.acq.simulator.retail.NapasRetailProfile.request(settings,(Map<String,Object>)context.get("snapshot"),
            cards.forExecution(UUID.fromString(context.get("executionId").toString())),((Number)context.get("amount")).longValue(),
            ((Number)context.get("reference")).longValue(),java.time.Instant.parse(context.get("instant").toString()));
    }

    public Map<String,Object> prepare(Map<String,Object> settings,long amount,String currency,long reference){
        return switch(settings.get("connector").toString()){
            case "ISO8583_TCP_LAB" -> RetailIsoCodec.trace(RetailIsoCodec.request(amount,reference));
            case "MOCK_JSON" -> Map.of("protocol","MOCK_JSON","transactionType","RETAIL","amountMinor",Long.toString(amount),"currency",currency);
            default -> throw new IllegalArgumentException("UNSUPPORTED_CONNECTOR");
        };
    }
    public Map<String,Object> exchange(Map<String,Object> settings,Map<String,Object> prepared,Runnable written)throws Failure{
        if("NAPAS_RETAIL_V1".equals(settings.get("connector"))){
            vn.acq.simulator.iso8583.IsoMessage request;
            try {request=build(settings,(Map<String,Object>)prepared.get("context"));}
            catch(Exception e){throw new Failure(true,"NAPAS_PREPARATION_FAILED",null);}
            return napas.exchange(settings,request,written);
        }
        if("MOCK_JSON".equals(settings.get("connector")))return mock.exchange(settings,prepared,written);
        if(!"ISO8583_TCP_LAB".equals(settings.get("connector")))throw new IllegalArgumentException("UNSUPPORTED_CONNECTOR");
        var fields=new TreeMap<Integer,String>();
        ((Map<?,?>)prepared.get("fields")).forEach((key,value)->fields.put(Integer.parseInt(key.toString()),value.toString()));
        try {return tcp.exchange(settings,new RetailIsoCodec.Message("0200",fields),written);}
        catch(RetailTcpConnector.Failure error){throw new Failure(error.notSent,error.code,error);}
    }
}
