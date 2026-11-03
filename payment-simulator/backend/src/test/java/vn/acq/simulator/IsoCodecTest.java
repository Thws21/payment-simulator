package vn.acq.simulator;

import org.junit.jupiter.api.Test;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.iso8583.FieldCatalog.Direction;
import vn.acq.simulator.iso8583.IsoCodec.Condition;
import vn.acq.simulator.iso8583.IsoCodec.ValidationContext;
import vn.acq.simulator.contract.BindingProfile;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class IsoCodecTest {
    final IsoCodec codec = new IsoCodec();
    static final String DIALECT = FieldCatalog.DEMONSTRATION_DIALECT;
    static final Direction REQUEST = Direction.ACQ_TO_SW;
    static ValidationContext retailContext() {
        return new ValidationContext(Map.of(19, Condition.NOT_APPLICABLE, 23, Condition.NOT_APPLICABLE,
                35, Condition.NOT_APPLICABLE, 52, Condition.NOT_APPLICABLE, 55, Condition.NOT_APPLICABLE,
                60, Condition.NOT_APPLICABLE), Map.of(), null);
    }
    static IsoMessage retail() {
        return IsoMessage.text("0200", Map.ofEntries(Map.entry(2,"9999990000000001"), Map.entry(3,"000000"),
                Map.entry(4,"000000000100"),Map.entry(7,"1103010203"),Map.entry(11,"123456"),
                Map.entry(12,"080203"),Map.entry(13,"1103"),Map.entry(18,"5999"),Map.entry(22,"012"),
                Map.entry(25,"00"),Map.entry(32,"999999"),Map.entry(37,"123456789012"),
                Map.entry(41,"TERM0001"),Map.entry(42,"DEMO00000000001"),
                Map.entry(43,"DEMO LOCATION                           "),Map.entry(49,"704")),true);
    }
    byte[] encode(IsoMessage m, String profile, Direction dir, ValidationContext c) {
        return codec.encodeDemonstration(m,profile,dir,c,DIALECT);
    }
    IsoMessage decode(byte[] b, String profile, Direction dir, ValidationContext c) {
        return codec.decodeDemonstration(b,profile,dir,c,DIALECT);
    }
    static IsoMessage with(IsoMessage m, int number, String value) {
        var fields=new TreeMap<>(m.fields());
        if(value==null) fields.remove(number); else fields.put(number,new IsoMessage.Text(value));
        return new IsoMessage(m.mti(),fields,m.secondaryBitmap());
    }
    @Test void allNineSourceProfilesAreConsumableResources() {
        int[] counts={6,8,39,39,33,33,32,31,31}; int index=0;
        for(var profile:FieldCatalog.profiles().values()) {
            assertThat(getClass().getResource("/contract/profiles/"+profile.id()+".yaml")).isNotNull();
            assertThat(profile.fields()).hasSize(counts[index++]);
            assertThat(new ArrayList<>(profile.fields().keySet())).isSorted().contains(1);
            assertThat(profile.primaryBitmap().format()).isEqualTo("an16");
            assertThat(profile.mtiFormat()).isEqualTo("n4");
            assertThat(profile.source()).startsWith("S2 ");
            for(var f:profile.fields().values()) {
                assertThat(f.rules()).hasSize(profile.directions().size());
                assertThat(f.notes()).isNotBlank();
            }
        }
        assertThat(FieldCatalog.profiles()).hasSize(9);
    }
    @Test void reversalColumnsAndSourceSymbolsRemainDistinct() {
        var retail=FieldCatalog.profile("retail-pos"); var reversal=FieldCatalog.profile("reversal-pos");
        assertThat(retail.directions()).containsExactly(Direction.ACQ_TO_SW,Direction.SW_TO_ISS,Direction.ISS_TO_SW,Direction.SW_TO_ACQ);
        assertThat(reversal.directions()).containsExactly(Direction.ACQ_TO_SW,Direction.SW_TO_ACQ,Direction.SW_TO_ISS,Direction.ISS_TO_SW);
        assertThat(retail.fields().get(60).rules()).containsExactly("C","C+","CE","C+");
        assertThat(reversal.fields().get(55).rules()).containsExactly("C","→","C","→");
        assertThat(reversal.fields().get(39).rule(reversal,Direction.SW_TO_ACQ)).isEqualTo("M");
        assertThat(reversal.mti(Direction.SW_TO_ACQ)).isEqualTo("0430");
        assertThat(FieldCatalog.profile("key-exchange").fields().get(53).rules()).containsExactly("O","OE");
    }
    @Test void sourceDiscrepanciesRemainExplicitWithoutChangingGeneralLabDefinitions() {
        var retail=FieldCatalog.profile("retail-pos");
        assertThat(retail.fields().get(54).format()).isEqualTo("an..40 LLLVAR");
        assertThat(retail.wireDefinitions().get(54).maxLength()).isEqualTo(40);
        assertThat(FieldDefinitions.ALL.get(54).maxLength()).isEqualTo(120);
        assertThat(retail.issues()).contains("RETAIL_DE54_SOURCE_AN40_VS_GENERAL_ANS120_UNRESOLVED");
        assertThat(FieldCatalog.profile("mini-atm").issues()).contains("MINI_DE48_EMPTY_AND_TRAILER_SEMANTICS_UNRESOLVED");
    }
    @Test void goldenRetailMatchesBytesFromHandWrittenDemonstrationOracle() {
        // Oracle tự viết: source UC01, ASCII/hex bitmap là quy ước demo; không phải vector NAPAS được duyệt.
        byte[] expected=("0200F238448108E080000000000000000000"+
                "16"+"9999990000000001"+"000000"+"000000000100"+"1103010203"+"123456"+
                "080203"+"1103"+"5999"+"012"+"00"+"06"+"999999"+"123456789012"+
                "TERM0001"+"DEMO00000000001"+"DEMO LOCATION                           "+"704").getBytes(StandardCharsets.US_ASCII);
        assertThat(encode(retail(),"retail-pos",REQUEST,retailContext())).isEqualTo(expected);
        assertThat(decode(expected,"retail-pos",REQUEST,retailContext())).isEqualTo(retail());
    }
    @Test void goldenNetworkSecondaryBitmapAndMtiAreExplicit() {
        var message=IsoMessage.text("0800",Map.of(7,"1103010203",11,"123456",32,"999999",70,"301"),true);
        byte[] expected="080082200001000000000400000000000000110301020312345606999999301".getBytes(StandardCharsets.US_ASCII);
        assertThat(encode(message,"network-management",Direction.MEMBER_TO_SW,ValidationContext.empty())).isEqualTo(expected);
        assertThat(decode(expected,"network-management",Direction.MEMBER_TO_SW,ValidationContext.empty())).isEqualTo(message);
        assertThatThrownBy(()->encode(new IsoMessage("0810",message.fields(),true),"network-management",Direction.MEMBER_TO_SW,ValidationContext.empty())).hasMessageContaining("PROFILE_MTI");
    }
    @Test void optionalPresentAndAbsentBothValid() {
        var optional=with(retail(),14,"2912");
        assertThat(decode(encode(optional,"retail-pos",REQUEST,retailContext()),"retail-pos",REQUEST,retailContext())).isEqualTo(optional);
        assertThat(decode(encode(retail(),"retail-pos",REQUEST,retailContext()),"retail-pos",REQUEST,retailContext()).fields()).doesNotContainKey(14);
    }
    @Test void conditionalRequiredNotAppliedAndUnresolvedAreDifferent() {
        var conditions=new HashMap<>(retailContext().conditions()); conditions.put(23,Condition.APPLIES);
        var chip=new ValidationContext(conditions,Map.of(),null);
        assertThatThrownBy(()->encode(retail(),"retail-pos",REQUEST,chip)).hasMessageContaining("PROFILE_REQUIRED");
        var present=with(retail(),23,"001");
        assertThat(decode(encode(present,"retail-pos",REQUEST,chip),"retail-pos",REQUEST,chip)).isEqualTo(present);
        assertThatThrownBy(()->encode(present,"retail-pos",REQUEST,retailContext())).hasMessageContaining("CONDITION_NOT_APPLICABLE");
        conditions.remove(23);
        assertThatThrownBy(()->encode(retail(),"retail-pos",REQUEST,new ValidationContext(conditions,Map.of(),null))).hasMessageContaining("CONDITION_UNRESOLVED");
        assertThatThrownBy(()->decode(new NapasCodec().encodeBody(retail()),"retail-pos",REQUEST,chip)).hasMessageContaining("PROFILE_REQUIRED");
    }
    static IsoMessage keyRequest() { return IsoMessage.text("0800",Map.of(7,"1103010203",11,"123456",32,"999999",48,"DEMO-KEY-REFERENCE",70,"161"),true); }
    static IsoMessage keyResponse() { var f=new TreeMap<>(keyRequest().fields()); f.put(39,new IsoMessage.Text("00")); return new IsoMessage("0810",f,true); }
    @Test void requiredEchoAndResponsePresenceAreValidatedOnBothPaths() {
        var context=new ValidationContext(Map.of(),keyRequest().fields(),null);
        assertThat(decode(encode(keyResponse(),"key-exchange",Direction.SW_TO_MEMBER,context),"key-exchange",Direction.SW_TO_MEMBER,context)).isEqualTo(keyResponse());
        assertThatThrownBy(()->encode(with(keyResponse(),11,"999999"),"key-exchange",Direction.SW_TO_MEMBER,context)).hasMessageContaining("PROFILE_ECHO");
        assertThatThrownBy(()->decode(new NapasCodec().encodeBody(with(keyResponse(),11,"999999")),"key-exchange",Direction.SW_TO_MEMBER,context)).hasMessageContaining("PROFILE_ECHO");
        assertThatThrownBy(()->encode(with(keyResponse(),39,null),"key-exchange",Direction.SW_TO_MEMBER,context)).hasMessageContaining("PROFILE_REQUIRED");
        assertThatThrownBy(()->encode(keyResponse(),"key-exchange",Direction.SW_TO_MEMBER,ValidationContext.empty())).hasMessageContaining("ECHO_SOURCE_REQUIRED");
    }
    @Test void optionalEchoMayBeOmittedButIfPresentMustEqualOriginal() {
        var original=with(keyRequest(),53,"1111111111111111");
        var context=new ValidationContext(Map.of(),original.fields(),null);
        assertThat(encode(keyResponse(),"key-exchange",Direction.SW_TO_MEMBER,context)).isNotEmpty();
        assertThat(encode(with(keyResponse(),53,"1111111111111111"),"key-exchange",Direction.SW_TO_MEMBER,context)).isNotEmpty();
        assertThatThrownBy(()->encode(with(keyResponse(),53,"2222222222222222"),"key-exchange",Direction.SW_TO_MEMBER,context)).hasMessageContaining("PROFILE_ECHO");
    }
    @Test void forwardedDirectionPreservesPresenceAndValue() {
        var f=new TreeMap<>(retail().fields());
        for(int n:new int[]{5,9,15,50,63}) f.put(n,new IsoMessage.Text(switch(n){case 5->"000000000100";case 9->"10000000";case 15->"1103";case 50->"704";default->"DEMOREF";}));
        var forwarded=new IsoMessage("0200",f,true);
        var context=new ValidationContext(retailContext().conditions(),Map.of(),retail());
        assertThat(encode(forwarded,"retail-pos",Direction.SW_TO_ISS,context)).isNotEmpty();
        assertThatThrownBy(()->encode(with(forwarded,14,"2912"),"retail-pos",Direction.SW_TO_ISS,context)).hasMessageContaining("FORWARD_PRESENCE");
        assertThatThrownBy(()->encode(with(forwarded,11,"654321"),"retail-pos",Direction.SW_TO_ISS,context)).hasMessageContaining("PROFILE_FORWARD");
    }
    @Test void unknownFieldAndForbiddenFieldNeverReachWire() {
        for(int n:new int[]{0,1,64,65,129,48,39}) {
            assertThatThrownBy(()->encode(with(retail(),n,"1"),"retail-pos",REQUEST,retailContext())).isInstanceOf(CodecException.class);
        }
    }
    @Test void sourceNumericFormatsAndLlvarLengthsAreEnforced() {
        assertThatThrownBy(()->encode(with(retail(),32,"A"),"retail-pos",REQUEST,retailContext())).hasMessageContaining("FIELD_CHARSET");
        assertThatThrownBy(()->encode(with(retail(),2,"1".repeat(20)),"retail-pos",REQUEST,retailContext())).hasMessageContaining("FIELD_LENGTH");
        byte[] valid=new NapasCodec().encodeBody(retail());
        for(String prefix:List.of("X6","99")) {
            byte[] bad=valid.clone(); bad[36]=(byte)prefix.charAt(0); bad[37]=(byte)prefix.charAt(1);
            assertThatThrownBy(()->decode(bad,"retail-pos",REQUEST,retailContext())).isInstanceOf(CodecException.class);
        }
    }
    @Test void primaryOnlyIsLabAndSourceDe1RequiresExplicitDemonstrationSecondary() {
        var primary=new IsoMessage("0200",retail().fields(),false);
        assertThat(new NapasCodec().decodeBody(new NapasCodec().encodeBody(primary)).secondaryBitmap()).isFalse();
        assertThatThrownBy(()->encode(primary,"retail-pos",REQUEST,retailContext())).hasMessageContaining("SECONDARY_BITMAP_REQUIRED");
        assertThatThrownBy(()->decode(new NapasCodec().encodeBody(primary),"retail-pos",REQUEST,retailContext())).hasMessageContaining("SECONDARY_BITMAP_REQUIRED");
    }
    @Test void unsupportedDialectProfileAndDirectionFailClosed() {
        assertThatThrownBy(()->codec.encodeDemonstration(retail(),"retail-pos",REQUEST,retailContext(),"BCD")).hasMessageContaining("UNSUPPORTED_DIALECT");
        assertThatThrownBy(()->encode(retail(),"unregistered",REQUEST,retailContext())).hasMessageContaining("UNSUPPORTED_PROFILE");
        assertThatThrownBy(()->encode(retail(),"retail-pos",Direction.MEMBER_TO_SW,retailContext())).hasMessageContaining("UNSUPPORTED_DIRECTION");
    }
    @Test void externalMetadataCannotPretendOperationalSecurityOrApprovedVectors() {
        var disabled=new BindingProfile("external","1",false,null,null,null,null,null);
        assertThatThrownBy(()->codec.encodeExternal(retail(),"retail-pos",REQUEST,retailContext(),disabled)).hasMessageContaining("INTEGRATION_CONTRACT_BLOCKED");
        assertThatThrownBy(()->codec.decodeExternal(new byte[0],"retail-pos",REQUEST,retailContext(),disabled)).hasMessageContaining("INTEGRATION_CONTRACT_BLOCKED");
    }
    @Test void everySourceTableRowIncludingOptionalAndConditionalHasIndependentFingerprint() throws Exception {
        // SHA256 của từng bảng DOCX gốc (MTI/bitmap/DE, format, ký hiệu, notes), không lấy từ YAML runtime.
        String[] expected={"5208a7615818afa3c7b1ffd3c015bf954c7e24e6505a9e7cedea58abe3da1225",
                "853d74067a0238740d6a3c4b172f878c7a7525216fb378f1ce44c074734d6806",
                "6b8e05862585c182a58fafe5fa4686aa9ee30bcefedee8ecc1336e50254081f0",
                "1af53fa09aeee42147776be2b13834071c109f9d40a4dd6b7407c6b1cfb3e7dd",
                "e8789783e4c06943bb4c7e86c2edf87d9b64a149e9984b1a6246831965188910",
                "7b62d8a7c8819caf820054a96e2584355f31ef7f499e22003b8d403f6fb170a4",
                "4a184dafcc080aebcea3db75b7d2b5c8b65bb61e8dd5c62b1e3b9b2b0f4a2d4f",
                "7f7ed52f601643cfcb48be82c488f551c61a1e004e0a4e46a71ce75d883155c6",
                "5f1695919169d166492ef7e594d8144159d9ca638bb92f051969c9a64b4d973f"};
        int index=0;
        for(var profile:FieldCatalog.profiles().values()) {
            var rows=new ArrayList<String>();
            rows.add("MTI|"+profile.mtiFormat()+"|"+String.join(" / ",profile.mtis())+"|"+profile.mtiNotes());
            var bitmap=profile.primaryBitmap();
            rows.add("Primary Bitmap|"+bitmap.format()+"|"+String.join(" / ",bitmap.rules())+"|"+bitmap.notes());
            for(var field:profile.fields().values()) rows.add("DE"+field.number()+"|"+field.format()+"|"+String.join(" / ",field.rules())+"|"+field.notes());
            String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(String.join("\n",rows).getBytes(StandardCharsets.UTF_8)));
            assertThat(hash).as(profile.id()).isEqualTo(expected[index++]);
        }
    }
    @Test void everyProfileDirectionRunsPresenceValidationBeforeReturningBytes() {
        for(var profile:FieldCatalog.profiles().values()) for(var direction:profile.directions()) {
            var empty=new IsoMessage(profile.mti(direction),Map.of(),true);
            assertThatThrownBy(()->encode(empty,profile.id(),direction,new ValidationContext(Map.of(19,Condition.NOT_APPLICABLE,23,Condition.NOT_APPLICABLE,35,Condition.NOT_APPLICABLE,38,Condition.NOT_APPLICABLE,52,Condition.NOT_APPLICABLE,55,Condition.NOT_APPLICABLE,60,Condition.NOT_APPLICABLE),Map.of(),empty)))
                    .as(profile.id()+":"+direction).hasMessageContaining("PROFILE_REQUIRED");
        }
    }
    @Test void allNineRequestProfilesHaveExecutableDemonstrationEnvelopes() {
        for(String profile:FieldCatalog.profiles().keySet()) {
            IsoMessage message;
            Direction direction=profile.equals("network-management")||profile.equals("key-exchange")?Direction.MEMBER_TO_SW:REQUEST;
            if(profile.equals("network-management")) message=IsoMessage.text("0800",Map.of(7,"1103010203",11,"123456",32,"999999",70,"301"),true);
            else if(profile.equals("key-exchange")) message=keyRequest();
            else if(profile.startsWith("reversal")) {
                var fields=new TreeMap<>(retail().fields());fields.remove(22);fields.remove(25);
                fields.put(90,new IsoMessage.Text("020012345611030102030000099999900000000000"));
                fields.put(128,new IsoMessage.Text("DEMO000000000000"));
                message=new IsoMessage("0420",fields,true);
            } else if(profile.endsWith("atm")) message=with(with(retail(),35,"9999990000000001=2912"),52,"DEMO000000000000");
            else message=retail();
            var context=new ValidationContext(retailContext().conditions(),retail().fields(),null);
            assertThat(decode(encode(message,profile,direction,context),profile,direction,context)).as(profile).isEqualTo(message);
        }
    }
    static IsoMessage retailResponse() {
        var fields=new TreeMap<>(retail().fields());
        for(int n:new int[]{22,25,42,43}) fields.remove(n);
        fields.put(5,new IsoMessage.Text("000000000100"));fields.put(9,new IsoMessage.Text("10000000"));
        fields.put(15,new IsoMessage.Text("1103"));fields.put(39,new IsoMessage.Text("00"));
        fields.put(50,new IsoMessage.Text("704"));fields.put(63,new IsoMessage.Text("DEMOREF"));
        fields.put(102,new IsoMessage.Text("DEMOACCOUNT"));
        return new IsoMessage("0210",fields,true);
    }
    static ValidationContext responseContext(IsoMessage response) {
        return new ValidationContext(Map.of(19,Condition.NOT_APPLICABLE,23,Condition.NOT_APPLICABLE,
                38,Condition.NOT_APPLICABLE,60,Condition.NOT_APPLICABLE),response.fields(),null);
    }
    @Test void sourceRetailDe54OverridesOnlyDemonstrationProfileAndEnforcesFortyAlphanumericBytes() {
        var response=with(retailResponse(),54,"A".repeat(40));var context=responseContext(response);
        assertThat(decode(encode(response,"retail-pos",Direction.ISS_TO_SW,context),"retail-pos",Direction.ISS_TO_SW,context)).isEqualTo(response);
        assertThatThrownBy(()->encode(with(response,54,"A".repeat(41)),"retail-pos",Direction.ISS_TO_SW,context)).hasMessageContaining("FIELD_LENGTH");
        assertThatThrownBy(()->encode(with(response,54,"+"),"retail-pos",Direction.ISS_TO_SW,context)).hasMessageContaining("FIELD_CHARSET");
    }
    @Test void conditionalEchoRequiresPresenceAndOriginalOnlyWhenApplied() {
        var response=with(retailResponse(),23,"001");
        var conditions=new HashMap<>(responseContext(response).conditions());conditions.put(23,Condition.APPLIES);
        var context=new ValidationContext(conditions,response.fields(),null);
        assertThat(encode(response,"retail-pos",Direction.ISS_TO_SW,context)).isNotEmpty();
        assertThatThrownBy(()->encode(with(response,23,null),"retail-pos",Direction.ISS_TO_SW,context)).hasMessageContaining("PROFILE_REQUIRED");
        assertThatThrownBy(()->encode(with(response,23,"002"),"retail-pos",Direction.ISS_TO_SW,context)).hasMessageContaining("PROFILE_ECHO");
    }
    @Test void unknownFieldsAreRejectedOnDecodeAndTrailingBytesAreNotIgnored() {
        var unsupported=with(retail(),48,"DEMO");
        assertThatThrownBy(()->decode(new NapasCodec().encodeBody(unsupported),"retail-pos",REQUEST,retailContext())).hasMessageContaining("UNSUPPORTED_FIELD");
        byte[] body=new NapasCodec().encodeBody(retail());
        assertThatThrownBy(()->decode(Arrays.copyOf(body,body.length+1),"retail-pos",REQUEST,retailContext())).hasMessageContaining("TRAILING_DATA");
    }
    static BindingProfile completeMetadata(String dialect) {
        var framing=new BindingProfile.Framing("BINARY_BIG_ENDIAN",2,false,true,"","US-ASCII","ASCII_HEX",4096);
        var leg=new BindingProfile.Leg("fixture-peer",BindingProfile.TcpRole.CLIENT,
                new BindingProfile.Endpoint("10.17.0.10",18001),new BindingProfile.Endpoint("10.17.0.11",18002),framing,
                new BindingProfile.Timeouts(1000,5000,15000),new BindingProfile.Security("fixture-tls","fixture-provider","fixture-approval"),
                "fixture-adapter",dialect,"fixture-network","fixture-correlation");
        return new BindingProfile("fixture-only","1",true,leg,leg,"fixture-rc","fixture-vectors","fixture-approval");
    }
    @Test void completeMetadataStillNeedsRealRuntimeGateAndUnknownDialectIsNotAssumedAscii() {
        var metadata=completeMetadata(DIALECT);
        assertThatThrownBy(()->codec.encodeExternal(retail(),"retail-pos",REQUEST,retailContext(),metadata)).hasMessageContaining("EXTERNAL_RUNTIME_GATE_REQUIRED");
        assertThatThrownBy(()->codec.decodeExternal(new byte[0],"retail-pos",REQUEST,retailContext(),metadata)).hasMessageContaining("EXTERNAL_RUNTIME_GATE_REQUIRED");
        assertThatThrownBy(()->codec.encodeExternal(retail(),"retail-pos",REQUEST,retailContext(),completeMetadata("BCD"))).hasMessageContaining("UNSUPPORTED_DIALECT");
    }
    static IsoMessage miniResponse() {
        var response=with(retailResponse(),48,"OPAQUE-DEMONSTRATION-ONLY");
        for(int n:new int[]{5,9,50,102}) response=with(response,n,null);
        return response;
    }
    @Test void miniMissingAndEmptyDe48AreDistinctAndOpaqueBodyDoesNotAssertStatementGrammar() {
        var response=miniResponse();var context=responseContext(response);
        assertThat(encode(response,"mini-atm",Direction.ISS_TO_SW,context)).isNotEmpty();
        assertThatThrownBy(()->encode(with(response,48,null),"mini-atm",Direction.ISS_TO_SW,context)).hasMessageContaining("PROFILE_REQUIRED");
        assertThatThrownBy(()->encode(with(response,48,""),"mini-atm",Direction.ISS_TO_SW,context)).hasMessageContaining("FIELD_SEMANTICS_UNRESOLVED");
        assertThatThrownBy(()->decode(new NapasCodec().encodeBody(with(response,48,"")),"mini-atm",Direction.ISS_TO_SW,context)).hasMessageContaining("FIELD_SEMANTICS_UNRESOLVED");
    }    @Test void forwardingInheritsOriginalEchoAndConditionalObligations() {
        var response=retailResponse();
        var context=new ValidationContext(responseContext(response).conditions(),response.fields(),response);
        assertThat(encode(response,"retail-pos",Direction.SW_TO_ACQ,context)).isNotEmpty();
        var changed=with(response,11,"999999");
        var badSource=new ValidationContext(context.conditions(),response.fields(),changed);
        assertThatThrownBy(()->encode(changed,"retail-pos",Direction.SW_TO_ACQ,badSource)).hasMessageContaining("PROFILE_ECHO");
        var chip=with(response,23,"001");var conditions=new HashMap<>(context.conditions());conditions.put(23,Condition.APPLIES);
        assertThat(encode(chip,"retail-pos",Direction.SW_TO_ACQ,new ValidationContext(conditions,chip.fields(),chip))).isNotEmpty();
        assertThatThrownBy(()->encode(chip,"retail-pos",Direction.SW_TO_ACQ,new ValidationContext(context.conditions(),chip.fields(),chip))).hasMessageContaining("CONDITION_NOT_APPLICABLE");
    }
    @Test void conditionalPlusAllowsContentChangeWithExplicitPresenceDecision() {
        var request=with(retail(),60,"DEMO ORIGINAL");var conditions=new HashMap<>(retailContext().conditions());conditions.put(60,Condition.APPLIES);
        var fields=new TreeMap<>(request.fields());
        fields.put(5,new IsoMessage.Text("000000000100"));fields.put(9,new IsoMessage.Text("10000000"));
        fields.put(15,new IsoMessage.Text("1103"));fields.put(50,new IsoMessage.Text("704"));fields.put(63,new IsoMessage.Text("DEMOREF"));
        fields.put(60,new IsoMessage.Text("DEMO MODIFIED"));
        var forwarded=new IsoMessage("0200",fields,true);
        assertThat(encode(forwarded,"retail-pos",Direction.SW_TO_ISS,new ValidationContext(conditions,Map.of(),request))).isNotEmpty();
    }}
