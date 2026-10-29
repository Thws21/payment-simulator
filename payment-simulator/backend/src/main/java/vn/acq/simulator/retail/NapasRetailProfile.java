package vn.acq.simulator.retail;

import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.transaction.port.CardWireSource;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

// Quy tắc riêng nhánh nội địa VND/thẻ từ/NO_PIN trong lab, không áp dụng cho mọi Purchase.
public final class NapasRetailProfile {
    private static final Set<Integer> REQUEST=Set.of(2,3,4,7,11,12,13,14,18,22,25,32,35,37,41,42,43,49);
    private static final Set<Integer> RESPONSE=Set.of(2,3,4,5,6,7,9,10,11,12,13,15,18,32,37,38,39,41,49,50,51,54,63,102);
    private static final int[] ECHO={2,3,4,7,11,12,13,18,32,37,41,49};
    public static void security(Map<String,Object> settings){
        if(!Boolean.FALSE.equals(settings.get("requiresPin"))||!Boolean.FALSE.equals(settings.get("requiresMac")))
            throw new CodecException("SECURITY_PROVIDER_REQUIRED",0,0);
    }
    public static IsoMessage request(Map<String,Object> settings,Map<String,Object> snapshot,CardWireSource.Card card,long amount,long reference,Instant instant){
        security(settings);
        if(amount<1||amount>9_999_999_999L||reference<1||reference>999999)throw new CodecException("RETAIL_RANGE",4,0);
        var terminal=(Map<?,?>)snapshot.get("terminal");var merchant=(Map<?,?>)snapshot.get("merchant");
        var utc=instant.atZone(ZoneOffset.UTC);var local=instant.atZone(ZoneOffset.ofHours(7));
        Map<Integer,String> f=new TreeMap<>();
        f.put(2,card.pan());f.put(3,"000000");f.put(4,String.format(Locale.ROOT,"%012d",amount*100));
        f.put(7,utc.format(DateTimeFormatter.ofPattern("MMddHHmmss")));f.put(11,String.format(Locale.ROOT,"%06d",reference));
        f.put(12,local.format(DateTimeFormatter.ofPattern("HHmmss")));f.put(13,local.format(DateTimeFormatter.ofPattern("MMdd")));
        f.put(14,card.expiry());f.put(18,(String)settings.get("mcc"));f.put(22,"022");f.put(25,"00");
        f.put(32,(String)settings.get("acquiringInstitutionId"));f.put(35,card.track2());
        f.put(37,String.format(Locale.ROOT,"%d%03d%02d%06d",utc.getYear()%10,utc.getDayOfYear(),utc.getHour(),reference));
        f.put(41,(String)terminal.get("communicationCode"));f.put(42,(String)merchant.get("communicationCode"));
        f.put(43,(String)settings.get("acceptorLocation"));f.put(49,"704");
        var result=IsoMessage.text("0200",f,true);validateRequest(result);return result;
    }
    public static void validateRequest(IsoMessage m){
        structure(m,"0200",REQUEST);require(m,REQUEST.stream().mapToInt(Integer::intValue).toArray());
        if(!"000000".equals(m.text(3))||!"704".equals(m.text(49))||!"022".equals(m.text(22))||!"00".equals(m.text(25)))bad("RETAIL_BRANCH",0);
        if(!m.text(2).matches("999999[0-9]{10}")||!m.text(35).startsWith(m.text(2)+"="+m.text(14))||!m.text(35).matches("[0-9]+=[0-9]+"))bad("RETAIL_CARD",35);
        if(Long.parseLong(m.text(4))==0||Long.parseLong(m.text(4))%100!=0)bad("RETAIL_AMOUNT",4);
        dates(m);int month=Integer.parseInt(m.text(14).substring(2));if(month<1||month>12)bad("RETAIL_DATE",14);
    }
    public static void validateResponse(IsoMessage request,IsoMessage response){
        structure(response,"0210",RESPONSE);
        require(response,2,3,4,5,7,9,11,12,13,15,18,32,37,39,41,49,50,63,102);
        for(int n:ECHO)if(!Objects.equals(request.text(n),response.text(n)))bad("RETAIL_ECHO",n);
        if("00".equals(response.text(39))&&(response.text(38)==null||response.text(38).isBlank()))bad("RETAIL_AUTHORIZATION",38);
        if(!response.text(5).equals(request.text(4))||!"704".equals(response.text(50))||
            IsoConversionRate.decode(response.text(9),9).compareTo(java.math.BigDecimal.ONE)!=0)bad("RETAIL_SETTLEMENT",5);
        if(response.text(63).length()!=16||response.text(102).isBlank())bad("RETAIL_REFERENCE",63);
        if(!"00".equals(response.text(39))&&!response.text(102).matches("0+"))bad("RETAIL_ACCOUNT",102);
        if(response.text(6)!=null&&(response.text(10)==null||response.text(51)==null))bad("RETAIL_BILLING",6);
        if(response.text(6)==null&&(response.text(10)!=null||response.text(51)!=null))bad("RETAIL_BILLING",6);
        if(response.text(10)!=null&&IsoConversionRate.decode(response.text(10),10).signum()<=0)bad("RETAIL_BILLING",10);
        if(response.text(54)!=null){
            String balances=response.text(54);
            if(!"00".equals(response.text(39))){if(!balances.equals("0".repeat(40)))bad("RETAIL_BALANCE",54);}
            else if(!balances.matches("(?:[0-9]{7}[CD](?:[0-9]{12}|E[0-9]{11})){2}"))bad("RETAIL_BALANCE",54);
        }
        dates(response);monthDay(response.text(15),15);
    }
    private static void structure(IsoMessage m,String mti,Set<Integer> allowed){
        new NapasCodec().encodeBody(m);
        if(!mti.equals(m.mti())||!m.secondaryBitmap())bad("RETAIL_ENVELOPE",0);
        for(int n:m.fields().keySet())if(!allowed.contains(n))bad("RETAIL_UNEXPECTED_FIELD",n);
    }
    private static void require(IsoMessage m,int... fields){for(int n:fields)if(m.text(n)==null||m.text(n).isBlank())bad("RETAIL_MISSING_FIELD",n);}
    private static void dates(IsoMessage m){
        monthDay(m.text(7).substring(0,4),7);monthDay(m.text(13),13);
        for(int n:new int[]{7,12}){String time=n==7?m.text(n).substring(4):m.text(n);
            try{LocalTime.of(Integer.parseInt(time.substring(0,2)),Integer.parseInt(time.substring(2,4)),Integer.parseInt(time.substring(4,6)));}
            catch(Exception e){bad("RETAIL_DATE",n);}}
    }
    private static void monthDay(String text,int field){try{MonthDay.of(Integer.parseInt(text.substring(0,2)),Integer.parseInt(text.substring(2)));}catch(Exception e){bad("RETAIL_DATE",field);}}
    private static void bad(String code,int field){throw new CodecException(code,field,0);}
    private NapasRetailProfile(){}
}
