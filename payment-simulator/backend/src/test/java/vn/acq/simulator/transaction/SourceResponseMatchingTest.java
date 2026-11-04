package vn.acq.simulator.transaction;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.iso8583.IsoCodec.Condition;
import vn.acq.simulator.napas.NapasCorrelation;
import static org.assertj.core.api.Assertions.*;

class SourceResponseMatchingTest {
    final NapasCorrelation correlation=new NapasCorrelation("stable-source-matching-secret-32-bytes");
    // Source S2 tr83–86: independent envelope fixture, not an approved external byte vector.
    static IsoMessage request(){return IsoMessage.text("0200",Map.ofEntries(
        Map.entry(2,"9999990000000001"),Map.entry(3,"000000"),Map.entry(4,"000000000100"),
        Map.entry(7,"1103010203"),Map.entry(11,"123456"),Map.entry(12,"080203"),Map.entry(13,"1103"),
        Map.entry(18,"5999"),Map.entry(22,"012"),Map.entry(25,"00"),Map.entry(32,"999999"),
        Map.entry(37,"123456789012"),Map.entry(41,"TERM0001"),Map.entry(42,"DEMO00000000001"),
        Map.entry(43,"DEMO LOCATION                           "),Map.entry(49,"704")),true);}
    static Map<Integer,Condition> conditions(){return Map.of(19,Condition.NOT_APPLICABLE,23,Condition.NOT_APPLICABLE,38,Condition.NOT_APPLICABLE,60,Condition.NOT_APPLICABLE);}
    static IsoMessage response(){
        var f=new TreeMap<Integer,IsoMessage.Value>();
        for(int n:new int[]{2,3,4,7,11,12,13,18,32,37,41,49})f.put(n,request().fields().get(n));
        for(var e:Map.of(5,"000000000200",9,"20000000",15,"1104",39,"Z9",50,"840",63,"UPSTREAMREF",102,"0").entrySet())f.put(e.getKey(),new IsoMessage.Text(e.getValue()));
        return new IsoMessage("0210",f,true);
    }
    static IsoMessage with(IsoMessage m,int field,String value){var f=new TreeMap<>(m.fields());if(value==null)f.remove(field);else f.put(field,new IsoMessage.Text(value));return new IsoMessage(m.mti(),f,true);}
    @Test void peerAndSourceProfileArePartOfLookup(){
        var a=correlation.prepareSource("peer-a","retail-pos",request(),conditions(),Map.of());
        var b=correlation.prepareSource("peer-b","retail-pos",request(),conditions(),Map.of());
        var c=correlation.prepareSource("peer-a","cash-atm",request(),conditions(),Map.of());
        assertThat(a.prepared()).isNotEqualTo(b.prepared()).isNotEqualTo(c.prepared());
    }
    @Test void endpointAcceptsInheritedSourceShapeWithoutInventingUpstreamEchoOrRcPolicy(){
        var prepared=correlation.prepareSource("peer-a","retail-pos",request(),conditions(),Map.of());
        var incoming=correlation.incomingSource("peer-a","retail-pos",response(),Instant.now());
        assertThatCode(()->incoming.validate(prepared.prepared())).doesNotThrowAnyException();
        var result=incoming.validate(prepared.prepared());
        assertThat(result.get("responseCode")).isEqualTo("Z9");assertThat(result.get("businessOutcome")).isEqualTo("UNKNOWN");
    }
    @Test void everyKnownOriginalEchoIsCheckedAndMandatoryOmissionCannotUseUnobservedForwarding(){
        var prepared=correlation.prepareSource("peer-a","retail-pos",request(),conditions(),Map.of()).prepared();
        for(int n:new int[]{2,3,4,7,11,12,13,18,32,37,41,49}){
            String original=response().text(n);String changed=(original.charAt(0)=='9'?"8":"9")+original.substring(1);
            assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",with(response(),n,changed),Instant.now()).validate(prepared)).as("echo DE"+n).isInstanceOf(CodecException.class);
            assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",with(response(),n,null),Instant.now()).validate(prepared)).as("required DE"+n).isInstanceOf(CodecException.class);
        }
        for(int n:new int[]{5,9,15,39,50,63,102})assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",with(response(),n,null),Instant.now()).validate(prepared)).as("inherited mandatory DE"+n).hasMessageContaining("PROFILE_REQUIRED");
    }
    @Test void unknownConditionsRemainUnresolvedAndConditionalEchoUsesActualOrigin(){
        var unresolved=new HashMap<>(conditions());unresolved.remove(23);
        var prepared=correlation.prepareSource("peer-a","retail-pos",request(),unresolved,Map.of()).prepared();
        assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",response(),Instant.now()).validate(prepared)).hasMessageContaining("CONDITION_UNRESOLVED");
        var applies=new HashMap<>(conditions());applies.put(23,Condition.APPLIES);
        var chip=correlation.prepareSource("peer-a","retail-pos",with(request(),23,"001"),applies,Map.of()).prepared();
        assertThatCode(()->correlation.incomingSource("peer-a","retail-pos",with(response(),23,"001"),Instant.now()).validate(chip)).doesNotThrowAnyException();
        assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",with(response(),23,"002"),Instant.now()).validate(chip)).hasMessageContaining("PROFILE_ECHO");
        assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",response(),Instant.now()).validate(chip)).hasMessageContaining("PROFILE_REQUIRED");
        assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",with(response(),23,"001"),Instant.now()).validate(correlation.prepareSource("peer-a","retail-pos",request(),conditions(),Map.of()).prepared())).hasMessageContaining("CONDITION_NOT_APPLICABLE");
    }
    @Test void optionalEchoMayBeAbsentAndIfPresentMustMatchKnownRequest(){
        var request=IsoMessage.text("0800",Map.of(7,"1103010203",11,"123456",32,"999999",48,"OPAQUE-EXCHANGE",53,"1111111111111111",70,"161"),true);
        var response=with(new IsoMessage("0810",request.fields(),true),39,"Z9");
        var prepared=correlation.prepareSource("peer-a","key-exchange",request,Map.of(),Map.of()).prepared();
        assertThatCode(()->correlation.incomingSource("peer-a","key-exchange",with(response,53,null),Instant.now()).validate(prepared)).doesNotThrowAnyException();
        assertThatCode(()->correlation.incomingSource("peer-a","key-exchange",response,Instant.now()).validate(prepared)).doesNotThrowAnyException();
        assertThatThrownBy(()->correlation.incomingSource("peer-a","key-exchange",with(response,53,"2222222222222222"),Instant.now()).validate(prepared)).hasMessageContaining("PROFILE_ECHO");
        var absentOrigin=correlation.prepareSource("peer-a","key-exchange",with(request,53,null),Map.of(),Map.of()).prepared();
        assertThatThrownBy(()->correlation.incomingSource("peer-a","key-exchange",response,Instant.now()).validate(absentOrigin)).hasMessageContaining("ECHO_SOURCE_REQUIRED");
    }
    @Test void optionalFieldsArePreservedAndChangedConditionalPlusIsNotInventedEcho(){
        var c=new HashMap<>(conditions());c.put(60,Condition.APPLIES);
        var original=with(request(),60,"ORIGINAL");var context=correlation.prepareSource("peer-a","retail-pos",original,c,Map.of());
        var f=new TreeMap<>(with(response(),60,"SW-CHANGED").fields());
        f.put(6,new IsoMessage.Text("000000000321"));f.put(10,new IsoMessage.Text("12000000"));f.put(51,new IsoMessage.Text("978"));
        f.put(54,new IsoMessage.Text("OPAQUE"));f.put(55,new IsoMessage.Binary(new byte[]{(byte)0x95,1,0}));f.put(128,new IsoMessage.Text("DEMOAUTHBLOCK123"));
        var message=new IsoMessage("0210",f,true);
        assertThatCode(()->correlation.incomingSource("peer-a","retail-pos",message,Instant.now()).validate(context.prepared())).doesNotThrowAnyException();
        var result=correlation.incomingSource("peer-a","retail-pos",message,Instant.now()).validate(context.prepared());
        assertThat(((Map<?,?>)result.get("fields")).keySet().stream().map(Object::toString).toList()).contains("6","10","51","54","55","60","128");
    }
    @Test void contextAndTraceNeverExposeRawSensitiveValuesAndContextIsImmutable()throws Exception{
        var request=with(with(with(request(),35,"9999990000000001=301200000000"),52,"PINBLOCKVALUE1234"),128,"AUTHBLOCKVALUE123");
        var c=new HashMap<>(conditions());var originals=new TreeMap<>(request.fields());
        var context=correlation.prepareSource("peer-a","retail-pos",request,c,originals);
        c.put(23,Condition.APPLIES);originals.clear();
        assertThat(context.conditions().get(23)).isEqualTo(Condition.NOT_APPLICABLE);
        assertThatThrownBy(()->context.echoDigests().clear()).isInstanceOf(UnsupportedOperationException.class);
        String persisted=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(context.prepared());
        assertThat(persisted).doesNotContain("9999990000000001","PINBLOCKVALUE1234","AUTHBLOCKVALUE123");
        assertThat(context.toString()).doesNotContain("999999");
        var unsafe=new IsoMessage("0210",request.fields(),true);
        String trace=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(correlation.incomingSource("peer-a","retail-pos",unsafe,Instant.now()).trace());
        assertThat(trace).doesNotContain("9999990000000001","PINBLOCKVALUE1234","AUTHBLOCKVALUE123");
    }
    @ParameterizedTest
    @ValueSource(strings={"retail-pos","cash-atm","balance-pos","balance-atm","mini-atm","reversal-pos","reversal-atm"})
    void allFinancialSourceProfilesCheckOriginalEchoAndOwnRequiredPayload(String profile){
        var f=new TreeMap<>(response().fields());
        boolean reversal=profile.startsWith("reversal-");
        if(profile.equals("cash-atm"))f.put(54,new IsoMessage.Text("0000000C000000000100"));
        if(profile.startsWith("balance-")||profile.equals("mini-atm")){
            for(int n:new int[]{5,9,50})f.remove(n);
            if(profile.startsWith("balance-"))f.put(54,new IsoMessage.Text("0000000C000000000100"));
            else f.put(48,new IsoMessage.Text("OPAQUE-STATEMENT"));
        }
        if(reversal){f.remove(102);f.put(128,new IsoMessage.Text("DEMOAUTHBLOCK123"));}
        var request=new IsoMessage(reversal?"0420":"0200",request().fields(),true);
        var response=new IsoMessage(reversal?"0430":"0210",f,true);
        var c=new HashMap<>(conditions());c.put(55,Condition.NOT_APPLICABLE);
        var prepared=correlation.prepareSource("peer-a",profile,request,c,Map.of()).prepared();
        assertThatCode(()->correlation.incomingSource("peer-a",profile,response,Instant.now()).validate(prepared)).doesNotThrowAnyException();
        assertThat(correlation.incomingSource("peer-a",profile,response,Instant.now()).validate(prepared))
            .containsEntry("responseCode","Z9").containsEntry(reversal?"reversalOutcome":"businessOutcome","UNKNOWN");
        assertThatThrownBy(()->correlation.incomingSource("peer-a",profile,with(response,4,"000000000999"),Instant.now()).validate(prepared)).hasMessageContaining("PROFILE_ECHO");
        int required=reversal?128:profile.startsWith("balance-")?54:profile.equals("mini-atm")?48:5;
        assertThatThrownBy(()->correlation.incomingSource("peer-a",profile,with(response,required,null),Instant.now()).validate(prepared)).hasMessageContaining("PROFILE_REQUIRED");
    }
    @Test void explicitlyKnownSettlementOriginIsCheckedWithoutInventingOne(){
        var prepared=correlation.prepareSource("peer-a","retail-pos",request(),conditions(),Map.of(15,new IsoMessage.Text("1104"))).prepared();
        assertThatCode(()->correlation.incomingSource("peer-a","retail-pos",response(),Instant.now()).validate(prepared)).doesNotThrowAnyException();
        assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",with(response(),15,"1105"),Instant.now()).validate(prepared)).hasMessageContaining("PROFILE_ECHO");
    }
    @Test void wrongMtiBadShapeAndUnexpectedFieldsAreRejectedBeforeResult(){
        var prepared=correlation.prepareSource("peer-a","retail-pos",request(),conditions(),Map.of()).prepared();
        for(var m:List.of(new IsoMessage("0810",response().fields(),true),with(response(),32,"ABC"),with(response(),54,"A".repeat(41)),with(response(),14,"3012"),with(response(),64,"A".repeat(16))))
            assertThatThrownBy(()->correlation.incomingSource("peer-a","retail-pos",m,Instant.now()).validate(prepared)).isInstanceOf(CodecException.class);
    }
}
