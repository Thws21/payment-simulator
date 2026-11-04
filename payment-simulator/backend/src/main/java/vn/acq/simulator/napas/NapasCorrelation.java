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
import vn.acq.simulator.transaction.port.ExecutionTransport;

@Component
public class NapasCorrelation {
    private final SecretKeySpec key;
    public NapasCorrelation(@Value("${acq.card-input-secret:${acq.jwt-secret}}") String secret){
        key=new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256");
    }
    public String key(IsoMessage message){
        String responseMti=switch(message.mti()){case "0200" -> "0210";case "0420" -> "0430";default -> message.mti();};
        return responseMti+"|"+String.join("|",Arrays.stream(new int[]{7,11,32,37,41}).mapToObj(n->Objects.toString(message.text(n),"")).toList());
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
    public record SourceContext(String profile,String peerDigest,String key,Map<Integer,IsoCodec.Condition> conditions,
            Map<Integer,String> echoDigests,Set<Integer> knownEchoSources){
        public SourceContext{conditions=Map.copyOf(conditions);echoDigests=Map.copyOf(echoDigests);knownEchoSources=Set.copyOf(knownEchoSources);}
        public Map<String,Object> prepared(){
            Map<String,String> c=new TreeMap<>(),e=new TreeMap<>();conditions.forEach((n,v)->c.put(n.toString(),v.name()));echoDigests.forEach((n,v)->e.put(n.toString(),v));
            return Map.of("verification",Map.of("kind","SOURCE_DEMONSTRATION_V1","profile",profile,"peerDigest",peerDigest,"key",key,
                "conditions",Map.copyOf(c),"echoDigests",Map.copyOf(e),"knownEchoSources",knownEchoSources.stream().sorted().toList()));
        }
        @Override public String toString(){return "SourceContext[REDACTED]";}
    }
    public SourceContext prepareSource(String peer,String profile,IsoMessage request,Map<Integer,IsoCodec.Condition> conditions,Map<Integer,IsoMessage.Value> originals){
        var catalog=FieldCatalog.profile(profile);var requestDirection=catalog.directions().getFirst();
        if(!catalog.mti(requestDirection).equals(request.mti()))throw new CodecException("PROFILE_MTI",0,0);
        var responseDirection=responseDirection(catalog);
        Map<Integer,IsoMessage.Value> echoValues=new TreeMap<>(request.fields());echoValues.putAll(originals);
        Map<Integer,String> digests=new TreeMap<>();Set<Integer> known=new TreeSet<>();
        for(var element:catalog.fields().values()){
            int n=element.number();if(n==1||!element.inheritedRule(catalog,responseDirection).endsWith("E"))continue;
            // Không có trong request ACQ và không có nguồn bổ sung: không khẳng định echo của dữ liệu switch sinh.
            if(!element.inheritedRule(catalog,requestDirection).equals("-")||originals.containsKey(n))known.add(n);
            if(echoValues.containsKey(n))digests.put(n,valueDigest(n,echoValues.get(n)));
        }
        return new SourceContext(profile,digest("peer",Objects.requireNonNull(peer)),sourceKey(peer,profile,request),conditions,digests,known);
    }
    public ExecutionTransport.Incoming incomingSource(String peer,String profile,IsoMessage message,java.time.Instant received){
        return new ExecutionTransport.Incoming(){
            public String correlationKey(){return sourceKey(peer,profile,message);}
            public java.time.Instant receivedAt(){return received;}
            public Map<String,Object> trace(){return Map.of("protocol","SOURCE_DEMONSTRATION_V1","profile",profile,"mti",message.mti(),"fields",IsoRedactor.trace(message).get("fields"));}
            public Map<String,Object> validate(Map<String,Object> prepared){
                SourceContext context=sourceContext(prepared);
                if(!context.profile().equals(profile)||!same(context.peerDigest(),digest("peer",peer))||!same(context.key(),correlationKey()))throw new CodecException("CORRELATION_MISMATCH",0,0);
                new IsoCodec().validateReceivedDemonstration(message,profile,context.conditions());
                var catalog=FieldCatalog.profile(profile);var direction=responseDirection(catalog);
                for(var element:catalog.fields().values()){
                    int n=element.number();if(n==1||!element.inheritedRule(catalog,direction).endsWith("E")||!message.fields().containsKey(n))continue;
                    String expected=context.echoDigests().get(n);
                    if(expected==null){if(context.knownEchoSources().contains(n))throw new CodecException("ECHO_SOURCE_REQUIRED",n,0);}
                    else if(!same(expected,valueDigest(n,message.fields().get(n))))throw new CodecException("PROFILE_ECHO",n,0);
                }
                var result=new LinkedHashMap<String,Object>(trace());result.put("responseCode",message.text(39));
                result.put(profile.startsWith("reversal-")?"reversalOutcome":"businessOutcome","UNKNOWN");
                result.put("upstreamForwardingEvidence","UNOBSERVED");
                result.put("responseDigest",digest("source-response",canonical(message)));
                return Collections.unmodifiableMap(result);
            }
            @Override public String toString(){return "SourceIncoming[REDACTED]";}
        };
    }
    private static FieldCatalog.Direction responseDirection(FieldCatalog.Profile profile){return profile.directions().contains(FieldCatalog.Direction.SW_TO_ACQ)?FieldCatalog.Direction.SW_TO_ACQ:FieldCatalog.Direction.SW_TO_MEMBER;}
    private String sourceKey(String peer,String profileId,IsoMessage message){
        var profile=FieldCatalog.profile(profileId);String mti=message.mti();
        if(mti.equals(profile.mti(profile.directions().getFirst())))mti=profile.mti(responseDirection(profile));
        var values=new ArrayList<String>(List.of(Objects.requireNonNull(peer),profileId,mti));
        for(int n:new int[]{7,11,32,37,41})values.add(Objects.toString(message.text(n),""));
        return "source-v1:"+digest("lookup",parts(values));
    }
    private String valueDigest(int n,IsoMessage.Value value){
        String text=value instanceof IsoMessage.Text t?"T"+t.value():"B"+HexFormat.of().formatHex(((IsoMessage.Binary)value).value());
        return digest("source-echo-"+n,text);
    }
    private static String parts(List<String> values){var b=new StringBuilder();for(String s:values)b.append(s.length()).append(':').append(s);return b.toString();}
    private static String canonical(IsoMessage message){
        var values=new ArrayList<String>();values.add(message.mti());values.add(Boolean.toString(message.secondaryBitmap()));
        message.fields().forEach((n,v)->{values.add(n.toString());values.add(v instanceof IsoMessage.Text t?"T"+t.value():"B"+HexFormat.of().formatHex(((IsoMessage.Binary)v).value()));});
        return parts(values);
    }
    private static boolean same(String a,String b){return MessageDigest.isEqual(a.getBytes(StandardCharsets.US_ASCII),b.getBytes(StandardCharsets.US_ASCII));}
    private static SourceContext sourceContext(Map<String,Object> prepared){
        var v=(Map<?,?>)prepared.get("verification");
        if(v==null||!"SOURCE_DEMONSTRATION_V1".equals(v.get("kind")))throw new CodecException("CORRELATION_CONTEXT_REQUIRED",0,0);
        Map<Integer,IsoCodec.Condition> conditions=new TreeMap<>();Map<Integer,String> echoes=new TreeMap<>();Set<Integer> known=new TreeSet<>();
        ((Map<?,?>)v.get("conditions")).forEach((n,c)->conditions.put(Integer.parseInt(n.toString()),IsoCodec.Condition.valueOf(c.toString())));
        ((Map<?,?>)v.get("echoDigests")).forEach((n,d)->echoes.put(Integer.parseInt(n.toString()),d.toString()));
        ((Collection<?>)v.get("knownEchoSources")).forEach(n->known.add(Integer.parseInt(n.toString())));
        return new SourceContext(v.get("profile").toString(),v.get("peerDigest").toString(),v.get("key").toString(),conditions,echoes,known);
    }
}
