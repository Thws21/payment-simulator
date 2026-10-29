package vn.acq.simulator.iso8583;

import java.util.*;

public final class IsoRedactor {
    public static Map<String,Object> trace(IsoMessage message){
        Map<String,String> fields=new TreeMap<>();
        message.fields().forEach((id,value)->{
            var definition=FieldDefinitions.ALL.get(id);
            fields.put(id.toString(),definition==null||definition.sensitive()?"[REDACTED]":
                value instanceof IsoMessage.Text t?t.value():"[REDACTED]");
        });
        return Map.of("protocol","NAPAS_RETAIL_V1","mti",message.mti(),"fields",fields);
    }
    private IsoRedactor(){}
}
