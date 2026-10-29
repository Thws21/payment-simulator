package vn.acq.simulator;

import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.retail.NapasRetailProfile;
import vn.acq.simulator.transaction.port.CardWireSource;
import com.fasterxml.jackson.databind.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;

class NapasCodecTest {
    final NapasCodec codec=new NapasCodec();
    static JsonNode vectors()throws Exception{return new ObjectMapper().readTree(Path.of("../test-vectors/napas-v1.json").toFile());}
    static IsoMessage message(JsonNode vector){
        Set<Integer> binary=new HashSet<>();vector.path("binary").forEach(n->binary.add(n.asInt()));
        Map<Integer,IsoMessage.Value> fields=new TreeMap<>();vector.path("fields").fields().forEachRemaining(e->{
            int n=Integer.parseInt(e.getKey());fields.put(n,binary.contains(n)?new IsoMessage.Binary(HexFormat.of().parseHex(e.getValue().asText())):new IsoMessage.Text(e.getValue().asText()));});
        return new IsoMessage(vector.path("mti").asText(),fields,vector.path("secondary").asBoolean());
    }
    @TestFactory Stream<DynamicTest> everyDefinedFieldHasBoundaries(){
        return FieldDefinitions.ALL.values().stream().map(f->DynamicTest.dynamicTest("DE"+f.number(),()->{
            IsoMessage.Value value=f.kind()==FieldDefinitions.Kind.BINARY?new IsoMessage.Binary(maxTlv()):new IsoMessage.Text("1".repeat(f.maxLength()));
            var m=new IsoMessage("0200",Map.of(f.number(),value),f.number()>64);
            assertThat(codec.decodeFrame(codec.encodeFrame(m))).isEqualTo(m);
            byte[] malformed=codec.encodeBody(m);
            int valueOffset=(m.secondaryBitmap()?36:20)+f.prefix();
            malformed[valueOffset]=0;
            assertThatThrownBy(()->codec.decodeBody(malformed)).isInstanceOf(CodecException.class);
            if(f.prefix()>0){
                byte[] oversized=codec.encodeBody(m);
                int prefixOffset=m.secondaryBitmap()?36:20;
                byte[] prefix=String.format(java.util.Locale.ROOT,"%0"+f.prefix()+"d",f.maxLength()+1).getBytes(StandardCharsets.US_ASCII);
                System.arraycopy(prefix,0,oversized,prefixOffset,prefix.length);
                assertThatThrownBy(()->codec.decodeBody(oversized)).isInstanceOf(CodecException.class);
            }
            IsoMessage.Value tooLong=f.kind()==FieldDefinitions.Kind.BINARY?new IsoMessage.Binary(new byte[256]):new IsoMessage.Text("1".repeat(f.maxLength()+1));
            assertThatThrownBy(()->codec.encodeBody(new IsoMessage("0200",Map.of(f.number(),tooLong),false))).isInstanceOf(CodecException.class);
            IsoMessage.Value invalid=f.kind()==FieldDefinitions.Kind.BINARY?new IsoMessage.Binary(new byte[]{(byte)0x9f}):new IsoMessage.Text("\u0000".repeat(f.maxLength()));
            assertThatThrownBy(()->codec.encodeBody(new IsoMessage("0200",Map.of(f.number(),invalid),false))).isInstanceOf(CodecException.class);
            var empty=f.kind()==FieldDefinitions.Kind.BINARY?new IsoMessage.Binary(new byte[0]):new IsoMessage.Text("");
            if(f.prefix()==0)assertThatThrownBy(()->codec.encodeBody(new IsoMessage("0200",Map.of(f.number(),empty),false))).isInstanceOf(CodecException.class);
            else assertThat(codec.decodeFrame(codec.encodeFrame(new IsoMessage("0200",Map.of(f.number(),empty),false))).fields().get(f.number())).isEqualTo(empty);
            if(f.kind()!=FieldDefinitions.Kind.BINARY)assertThatThrownBy(()->codec.encodeBody(new IsoMessage("0200",Map.of(f.number(),new IsoMessage.Binary(new byte[]{1})),false))).isInstanceOf(CodecException.class);
        }));
    }
    private byte[] maxTlv(){byte[] data=new byte[255];data[0]=0x5a;data[1]=(byte)0x81;data[2]=(byte)252;return data;}
    @Test void reviewedFieldCatalogMatchesIndependentGoDefinition()throws Exception{
        var definitions=new ObjectMapper().readTree(Path.of("../tools/retail-tcp-mock/napas_spec.json").toFile()).path("fields");
        Set<Integer> numbers=new TreeSet<>();definitions.fieldNames().forEachRemaining(n->{if(!"0".equals(n))numbers.add(Integer.parseInt(n));});
        assertThat(FieldDefinitions.ALL.keySet()).isEqualTo(numbers);
        for(var field:FieldDefinitions.ALL.values()){
            var independent=definitions.path(Integer.toString(field.number()));
            assertThat(field.maxLength()).as("DE%d length",field.number()).isEqualTo(independent.path("len").asInt());
            String prefix=field.prefix()==0?"fixed":field.prefix()==2?"ascii_ll":"ascii_lll";
            assertThat(prefix).as("DE%d prefix",field.number()).isEqualTo(independent.path("prefixer").asText());
        }
    }
    @Test void goldenBytesAreExactAndBidirectional()throws Exception{
        for(var vector:vectors()){
            byte[] expected=HexFormat.of().parseHex(vector.path("frameHex").asText());
            assertThat(codec.encodeFrame(message(vector))).as(vector.path("name").asText()).isEqualTo(expected);
            assertThat(codec.decodeFrame(expected)).isEqualTo(message(vector));
        }
    }
    @Test void builderMatchesGoldenAndUtcRrn()throws Exception{
        var settings=new HashMap<String,Object>();settings.put("requiresPin",false);settings.put("requiresMac",false);settings.put("mcc","5999");settings.put("acquiringInstitutionId","999999");settings.put("acceptorLocation","ACQ TEST BANK          HANOI         VNM");
        var snapshot=Map.<String,Object>of("terminal",Map.of("communicationCode","00010001"),"merchant",Map.of("communicationCode","SIMMER000000001"));
        var expected=message(vectors().get(0));
        var request=NapasRetailProfile.request(settings,snapshot,new CardWireSource.Card(expected.text(2),expected.text(14),expected.text(35)),150000,6,Instant.parse("2026-10-19T03:33:17Z"));
        assertThat(request).isEqualTo(expected);
        NapasRetailProfile.validateResponse(request,message(vectors().get(1)));
        settings.put("requiresMac",true);
        assertThatThrownBy(()->NapasRetailProfile.request(settings,snapshot,new CardWireSource.Card("","",""),1,1,Instant.now())).isInstanceOf(CodecException.class).hasMessageContaining("SECURITY_PROVIDER_REQUIRED");
    }
    @Test void conversionRatesFollowSourceDecimalPosition()throws Exception{
        assertThat(IsoConversionRate.decode("71212345",9)).isEqualByComparingTo("0.1212345");
        assertThat(IsoConversionRate.decode("67123890",10)).isEqualByComparingTo("7.123890");
        assertThat(IsoConversionRate.decode("00000001",9)).isEqualByComparingTo("1");
        assertThat(IsoConversionRate.decode("10000010",9)).isEqualByComparingTo("1");
        assertThat(IsoConversionRate.decode("10000000",9)).isZero();
        assertThatThrownBy(()->IsoConversionRate.decode("81234567",9)).isInstanceOf(CodecException.class);
        var request=message(vectors().get(0));var response=message(vectors().get(1));
        var badRate=new TreeMap<>(response.fields());badRate.put(9,new IsoMessage.Text("10000000"));
        assertThatThrownBy(()->NapasRetailProfile.validateResponse(request,new IsoMessage("0210",badRate,true))).isInstanceOf(CodecException.class).hasMessageContaining("RETAIL_SETTLEMENT");
    }
    @Test void bitmapBoundariesAndUnsupportedFields(){
        var empty=IsoMessage.text("0800",Map.of(),true);
        assertThat(new String(codec.encodeBody(empty),StandardCharsets.US_ASCII)).isEqualTo("080080000000000000000000000000000000");
        assertThat(codec.decodeBody(codec.encodeBody(empty))).isEqualTo(empty);
        for(int n:new int[]{0,1,64,65,129})assertThatThrownBy(()->codec.encodeBody(IsoMessage.text("0800",Map.of(n,"1"),false))).isInstanceOf(CodecException.class);
        assertThatThrownBy(()->codec.decodeBody("080080000000000000008000000000000000".getBytes(StandardCharsets.US_ASCII))).isInstanceOf(CodecException.class).hasMessageContaining("DE=65");
        assertThatThrownBy(()->codec.decodeBody("08000000000000000001".getBytes(StandardCharsets.US_ASCII))).isInstanceOf(CodecException.class).hasMessageContaining("DE=64");
        var last=IsoMessage.text("0800",Map.of(128,"0123456789ABCDEF"),true);
        assertThat(codec.decodeBody(codec.encodeBody(last))).isEqualTo(last);
    }
    @Test void rejectsEveryTruncationAndTrailingData()throws Exception{
        byte[] frame=HexFormat.of().parseHex(vectors().get(0).path("frameHex").asText());
        byte[] body=IsoFraming.decode(frame);
        for(int i=0;i<body.length;i++){final byte[] cut=Arrays.copyOf(body,i);assertThatThrownBy(()->codec.decodeBody(cut)).isInstanceOf(CodecException.class);}
        assertThatThrownBy(()->codec.decodeBody(Arrays.copyOf(body,body.length+1))).isInstanceOf(CodecException.class);
        assertThatThrownBy(()->codec.decodeFrame(Arrays.copyOf(frame,frame.length+1))).isInstanceOf(CodecException.class);
        body[36]='X';assertThatThrownBy(()->codec.decodeBody(body)).isInstanceOf(CodecException.class).hasMessageContaining("PREFIX");
    }
    @Test void binaryTlvValidationAndDefensiveCopies(){
        for(String hex:List.of("9f","5a80","5a0201","e1035a0201","5a810100","1f800100","0000","ff00")){
            assertThatThrownBy(()->BerTlv.validate(HexFormat.of().parseHex(hex),0)).isInstanceOf(CodecException.class);
        }
        byte[] bytes=HexFormat.of().parseHex("9f0206000000000100");var value=new IsoMessage.Binary(bytes);bytes[0]=0;
        byte[] copy=value.value();copy[0]=0;assertThat(value.value()[0]).isEqualTo((byte)0x9f);
        assertThatThrownBy(()->codec.encodeBody(IsoMessage.text("0200",Map.of(43,"Đ".repeat(40)),false))).isInstanceOf(CodecException.class).hasMessageContaining("CHARSET");
    }
    @Test void responseMissingEchoAndConditionalFieldsNeverApprove()throws Exception{
        var request=message(vectors().get(0));var response=message(vectors().get(1));
        var emptyAcquirer=new TreeMap<>(request.fields());emptyAcquirer.put(32,new IsoMessage.Text(""));
        assertThatThrownBy(()->NapasRetailProfile.validateRequest(new IsoMessage("0200",emptyAcquirer,true))).isInstanceOf(CodecException.class).hasMessageContaining("RETAIL_MISSING_FIELD");
        for(int n:new int[]{2,5,9,15,38,39,50,63,102}){
            var fields=new TreeMap<>(response.fields());fields.remove(n);
            assertThatThrownBy(()->NapasRetailProfile.validateResponse(request,new IsoMessage("0210",fields,true))).isInstanceOf(CodecException.class);
        }
        var fields=new TreeMap<>(response.fields());fields.put(37,new IsoMessage.Text("999999999999"));
        assertThatThrownBy(()->NapasRetailProfile.validateResponse(request,new IsoMessage("0210",fields,true))).isInstanceOf(CodecException.class).hasMessageContaining("ECHO");
        var securityFields=new TreeMap<>(response.fields());securityFields.put(52,new IsoMessage.Text("0".repeat(16)));
        assertThatThrownBy(()->NapasRetailProfile.validateResponse(request,new IsoMessage("0210",securityFields,true))).isInstanceOf(CodecException.class);
    }
    @Test void redactionAndStreamingFrames()throws Exception{
        var request=message(vectors().get(0));var fields=new TreeMap<>(request.fields());
        fields.put(52,new IsoMessage.Text("0123456789ABCDEF"));fields.put(128,new IsoMessage.Text("FEDCBA9876543210"));
        String trace=new ObjectMapper().writeValueAsString(IsoRedactor.trace(new IsoMessage("0200",fields,true)));
        assertThat(trace).doesNotContain(request.text(2),request.text(35),"0123456789ABCDEF","FEDCBA9876543210");
        assertThat(request.toString()).doesNotContain(request.text(2));
        byte[] frame=codec.encodeFrame(request);var stream=new java.io.ByteArrayOutputStream();stream.write(frame);stream.write(frame);
        var input=new java.io.ByteArrayInputStream(stream.toByteArray());
        assertThat(codec.decodeBody(IsoFraming.readBody(input))).isEqualTo(request);
        assertThat(codec.decodeBody(IsoFraming.readBody(input))).isEqualTo(request);assertThat(input.available()).isZero();
    }
}
