package vn.acq.simulator.napas;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.retail.NapasRetailProfile;

@Component
public class NapasCorrelation {
    private final SecretKeySpec key;
    public NapasCorrelation(@Value("${acq.card-input-secret:${acq.jwt-secret}}") String secret){
        key=new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256");
    }
    public String key(IsoMessage message){
        return ("0420".equals(message.mti())||"0430".equals(message.mti())?"0430":"0210")+"|"+String.join("|",Arrays.stream(new int[]{7,11,32,37,41}).mapToObj(n->Objects.toString(message.text(n),"")).toList());
    }
    private String digest(String purpose,String text){
        try{var mac=Mac.getInstance("HmacSHA256");mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(("acq/napas/"+purpose+"/v1\0"+text).getBytes(StandardCharsets.UTF_8)));
        }catch(Exception e){throw new IllegalStateException("CORRELATION_DIGEST_FAILED");}
    }
    public Map<String,Object> prepare(IsoMessage request){
        return prepare(request,false);
    }
    public Map<String,Object> prepare(IsoMessage request,boolean lab){
        Map<String,String> echo=new TreeMap<>();
        for(int n:new int[]{3,4,7,11,12,13,18,32,37,41,49})echo.put(Integer.toString(n),request.text(n));
        if(lab&&request.text(15)!=null)echo.put("15",request.text(15));
        return Map.of("key",key(request),"echo",echo,"panDigest",digest("pan",request.text(2)),"lab",lab,"requestMti",request.mti());
    }
    public Map<String,Object> validate(Map<String,Object> prepared,IsoMessage response){
        var expected=(Map<?,?>)prepared.get("verification");
        if(expected==null||response==null||response.text(2)==null||!MessageDigest.isEqual(expected.get("panDigest").toString().getBytes(StandardCharsets.US_ASCII),
            digest("pan",response.text(2)).getBytes(StandardCharsets.US_ASCII)))throw new IllegalArgumentException("PAN_ECHO_MISMATCH");
        Map<Integer,String> echo=new TreeMap<>();
        ((Map<?,?>)expected.get("echo")).forEach((n,v)->echo.put(Integer.parseInt(n.toString()),v.toString()));
        echo.put(2,response.text(2));
        if(Boolean.TRUE.equals(expected.get("lab")))AcqIsoLabProfile.validateResponse(IsoMessage.text(expected.get("requestMti").toString(),echo,true),response);
        else NapasRetailProfile.validateResponse(IsoMessage.text("0200",echo,true),response);
        var result=new LinkedHashMap<String,Object>(IsoRedactor.trace(response));
        String code=response.text(39);result.put("responseCode",code);
        result.put("businessOutcome","00".equals(code)?"APPROVED":"05".equals(code)?"DECLINED":"UNKNOWN");
        if(Boolean.TRUE.equals(expected.get("lab"))){
            result.put("protocol",AcqIsoLabProfile.NAME);
            if("0430".equals(response.mti())){result.remove("businessOutcome");result.put("reversalOutcome","00".equals(code)?"ACKNOWLEDGED":"05".equals(code)?"REJECTED":"UNKNOWN");}
            if(response.text(54)!=null)result.put("additionalAmounts",response.text(54));
        }
        // So sánh toàn bộ nội dung wire, kể cả trường đã che trong trace.
        result.put("responseDigest",digest("response",HexFormat.of().formatHex(new NapasCodec().encodeBody(response))));
        return result;
    }
}
