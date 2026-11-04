package vn.acq.simulator.retail;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.security.SecurityProvider;
import vn.acq.simulator.transaction.port.CardWireSource;
import vn.acq.simulator.transport.NetworkSession;

/** Chính sách demo được cấp theo connection version; không phải mapping NAPAS được duyệt. */
public final class SourceRetailProfile {
    public static final String NAME="SOURCE_RETAIL_DEMONSTRATION_V1";
    private final Map<String,Object> settings;
    private final Map<Integer,IsoCodec.Condition> conditions;
    private final Map<String,String> outcomes;
    private final String policyId;
    private final NetworkSession.DemonstrationPolicy policy;
    @SuppressWarnings("unchecked")
    public SourceRetailProfile(Map<String,Object> settings){
        this.settings=Map.copyOf(settings);
        if(!NAME.equals(settings.get("connector"))||!Boolean.TRUE.equals(settings.get("persistent"))
                ||!FieldCatalog.DEMONSTRATION_DIALECT.equals(settings.get("dialect"))
                ||!"DEMONSTRATION_ASCII4_BODY_LENGTH".equals(settings.get("framing")))bad("DEMONSTRATION_BINDING_REQUIRED");
        text("logicalPeerId","[A-Za-z0-9_.-]{1,100}");text("acquiringInstitutionId","[0-9]{1,11}");
        text("mcc","[0-9]{4}");text("acceptorLocation","[ -~]{40}");text("processingCode","00[0-9]{2}00");
        text("entryMode","[0-9]{3}");text("posCondition","[0-9]{2}");
        if(!"VND".equals(settings.get("currency"))||!"704".equals(settings.get("currencyNumeric"))
                ||!(settings.get("wireAmountDecimals") instanceof Number n)||n.intValue()!=0||n.doubleValue()!=0)
            bad("DEMONSTRATION_CURRENCY_REQUIRED");
        if(!(settings.get("requiresPin") instanceof Boolean)||!(settings.get("requiresMac") instanceof Boolean))bad("SECURITY_REQUIREMENTS_REQUIRED");
        Map<Integer,IsoCodec.Condition> c=new TreeMap<>();
        if(!(settings.get("conditions") instanceof Map<?,?>))bad("SOURCE_CONDITIONS_REQUIRED");
        ((Map<?,?>)settings.get("conditions")).forEach((key,value)->c.put(Integer.valueOf(key.toString()),IsoCodec.Condition.valueOf(value.toString())));
        // DE38 thuộc nhánh phản hồi; giá trị cấu hình cũ không được đóng băng quyết định này.
        c.remove(38);
        if(!c.keySet().equals(Set.of(19,23,35,52,55,60))||c.containsValue(IsoCodec.Condition.UNRESOLVED))bad("SOURCE_CONDITIONS_REQUIRED");
        // Nguồn fixture runtime hiện có là thẻ từ; chip/UPI/CBFT chưa có bộ dữ liệu được cấp.
        for(int field:new int[]{19,23,55,60})if(c.get(field)!=IsoCodec.Condition.NOT_APPLICABLE)bad("SOURCE_FIXTURE_CONDITION_UNSUPPORTED");
        if(c.get(35)!=IsoCodec.Condition.APPLIES||((c.get(52)==IsoCodec.Condition.APPLIES)!=Boolean.TRUE.equals(settings.get("requiresPin"))))bad("SOURCE_FIXTURE_CONDITION_MISMATCH");
        c.put(38,IsoCodec.Condition.UNRESOLVED);conditions=Map.copyOf(c);
        if(!(settings.get("demonstrationPolicy") instanceof Map<?,?> p)||!(p.get("id") instanceof String id)||id.isBlank())throw new IllegalArgumentException("DEMONSTRATION_POLICY_REQUIRED");
        policyId=id;
        Map<String,String> o=new TreeMap<>();
        if(!(p.get("responseOutcomes") instanceof Map<?,?> mapping))throw new IllegalArgumentException("DEMONSTRATION_RC_POLICY_REQUIRED");
        mapping.forEach((key,value)->{if(!key.toString().matches("[A-Za-z0-9]{2}")||!Set.of("APPROVED","DECLINED","UNKNOWN").contains(value.toString()))bad("DEMONSTRATION_RC_POLICY_REQUIRED");o.put(key.toString(),value.toString());});
        outcomes=Map.copyOf(o);
        if(!(p.get("signonRequired") instanceof Boolean)||!(p.get("keyExchangeRequired") instanceof Boolean)||!(p.get("acceptedNetworkCodes") instanceof List<?> codes))throw new IllegalArgumentException("DEMONSTRATION_NETWORK_POLICY_REQUIRED");
        policy=new NetworkSession.DemonstrationPolicy(new HashSet<>((List<String>)codes),(Boolean)p.get("signonRequired"),(Boolean)p.get("keyExchangeRequired"),references());
    }
    public String peer(){return settings.get("logicalPeerId").toString();}
    public Map<Integer,IsoCodec.Condition> conditions(){return conditions;}
    public NetworkSession.DemonstrationPolicy policy(){return policy;}
    public SecurityProvider.References references(){return new SecurityProvider.References((String)settings.get("securityProviderRef"),(String)settings.get("credentialRef"),(String)settings.get("pinKeyRef"),(String)settings.get("macKeyRef"),Boolean.TRUE.equals(settings.get("requiresPin")),Boolean.TRUE.equals(settings.get("requiresMac")));}
    public Map<String,Object> responsePolicy(){return Map.of("scope",NAME,"id",policyId,"responseOutcomes",outcomes);}
    public IsoMessage request(Map<String,Object> context,CardWireSource.Card card,SecurityProvider security){
        var snapshot=(Map<?,?>)context.get("snapshot");var terminal=(Map<?,?>)snapshot.get("terminal");var merchant=(Map<?,?>)snapshot.get("merchant");
        long amount=((Number)context.get("amount")).longValue(),reference=((Number)context.get("reference")).longValue();
        if(amount<1||amount>999_999_999_999L||reference<1||reference>999999)bad("SOURCE_RETAIL_RANGE");
        var instant=Instant.parse(context.get("instant").toString());var utc=instant.atZone(ZoneOffset.UTC);var local=instant.atZone(ZoneOffset.ofHours(7));
        Map<Integer,String> f=new TreeMap<>();f.put(2,card.pan());f.put(3,(String)settings.get("processingCode"));f.put(4,String.format(Locale.ROOT,"%012d",amount));
        f.put(7,utc.format(DateTimeFormatter.ofPattern("MMddHHmmss")));f.put(11,String.format(Locale.ROOT,"%06d",reference));
        f.put(12,local.format(DateTimeFormatter.ofPattern("HHmmss")));f.put(13,local.format(DateTimeFormatter.ofPattern("MMdd")));
        f.put(14,card.expiry());f.put(18,(String)settings.get("mcc"));f.put(22,(String)settings.get("entryMode"));f.put(25,(String)settings.get("posCondition"));
        f.put(32,(String)settings.get("acquiringInstitutionId"));f.put(35,card.track2());
        f.put(37,String.format(Locale.ROOT,"%d%03d%02d%06d",utc.getYear()%10,utc.getDayOfYear(),utc.getHour(),reference));
        f.put(41,(String)terminal.get("communicationCode"));f.put(42,(String)merchant.get("communicationCode"));f.put(43,(String)settings.get("acceptorLocation"));f.put(49,(String)settings.get("currencyNumeric"));
        var protectedMessage=security.protect(IsoMessage.text("0200",f,true),references()).message();
        body(protectedMessage);return protectedMessage;
    }
    public byte[] body(IsoMessage message){return new IsoCodec().encodeDemonstration(message,"retail-pos",FieldCatalog.Direction.ACQ_TO_SW,new IsoCodec.ValidationContext(conditions,Map.of(),null),FieldCatalog.DEMONSTRATION_DIALECT);}
    private void text(String key,String regex){if(!(settings.get(key) instanceof String s)||!s.matches(regex))bad("DEMONSTRATION_CONFIGURATION_INVALID");}
    private static void bad(String code){throw new IllegalArgumentException(code);}
    @Override public String toString(){return "SourceRetailProfile[REDACTED]";}
}
