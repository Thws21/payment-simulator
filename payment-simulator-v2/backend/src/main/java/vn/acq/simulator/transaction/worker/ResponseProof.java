package vn.acq.simulator.transaction.worker;

import java.util.*;
import vn.acq.simulator.integration.iso8583.dto.RequestContext;

/** Internal durable protocol context only, never a query/WS DTO. */
public final class ResponseProof {
    private ResponseProof() {}
    public static Map<String,Object> store(RequestContext proof) {
        var echo=new TreeMap<String,String>();proof.echoes().forEach((n,v)->echo.put(n.toString(),v));
        return Map.of("transactionId",proof.transactionId().toString(),"transactionType",proof.transactionType(),"expectedMti",proof.expectedMti(),"echoes",echo,"panProof",proof.panProof());
    }
    public static RequestContext read(Map<String,Object> context) {
        var p=(Map<?,?>)context.get("responseProof");if(p==null)throw new IllegalArgumentException("Missing response proof");
        var echo=new TreeMap<Integer,String>();((Map<?,?>)p.get("echoes")).forEach((n,v)->echo.put(Integer.parseInt(n.toString()),v.toString()));
        return new RequestContext(UUID.fromString(p.get("transactionId").toString()),p.get("transactionType").toString(),p.get("expectedMti").toString(),echo,p.get("panProof").toString());
    }
}
