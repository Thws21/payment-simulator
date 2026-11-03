package vn.acq.simulator.napas;

import java.time.Instant;
import java.util.*;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.retail.NapasRetailProfile;
import vn.acq.simulator.transaction.port.CardWireSource;

/** Profile lab dựa trên NAPAS Part II §7.2; chủ động bỏ PIN/MAC, không dùng cho kết nối ngoài. */
public final class AcqIsoLabProfile {
    public static final String NAME="ACQ_ISO8583_LAB_V1";
    private static final Set<Integer> REQUEST=Set.of(2,3,4,7,11,12,13,14,18,22,25,32,35,37,41,42,43,49);
    public static IsoMessage request(Map<String,Object> settings,Map<String,Object> snapshot,CardWireSource.Card card,
            String type,long amount,long reference,Instant instant,IsoMessage original){
        var base=NapasRetailProfile.request(settings,snapshot,card,Math.max(1,amount),reference,instant);
        Map<Integer,String> fields=new TreeMap<>();base.fields().keySet().forEach(n->fields.put(n,base.text(n)));
        fields.put(3,switch(type){case "CASH"->"010000";case "BALANCE_INQUIRY"->"300000";default->"000000";});
        if("BALANCE_INQUIRY".equals(type))fields.put(4,"000000000000");
        String mti="0200";
        if("REVERSAL".equals(type)){
            if(original==null||!"0200".equals(original.mti()))throw new IllegalArgumentException("ORIGINAL_REQUIRED");
            mti="0420";fields.put(15,original.text(13));fields.put(3,original.text(3));fields.put(4,original.text(4));fields.put(37,original.text(37));
            fields.put(90,original.mti()+original.text(11)+original.text(7)+String.format(Locale.ROOT,"%011d",Long.parseLong(original.text(32)))+"00000000000");
        }
        var result=IsoMessage.text(mti,fields,true);validateRequest(result);return result;
    }
    public static void validateRequest(IsoMessage m){
        new NapasCodec().encodeBody(m);
        boolean reversal="0420".equals(m.mti());
        if(!reversal&&!"0200".equals(m.mti()))bad("LAB_MTI");
        for(int n:REQUEST)if(m.text(n)==null||m.text(n).isBlank())bad("LAB_MISSING_FIELD");
        for(int n:m.fields().keySet())if(!REQUEST.contains(n)&&!(reversal&&(n==90||n==15)))bad("LAB_UNEXPECTED_FIELD");
        if(!Set.of("000000","010000","300000").contains(m.text(3))||!"704".equals(m.text(49))||!"022".equals(m.text(22))||!"00".equals(m.text(25)))bad("LAB_BRANCH");
        long amount=Long.parseLong(m.text(4));
        if(amount%100!=0||("300000".equals(m.text(3))?amount!=0:amount<=0))bad("LAB_AMOUNT");
        // Tái sử dụng kiểm tra ngày, thẻ và envelope Retail; chỉ chuẩn hóa hai trường khác nghiệp vụ.
        Map<Integer,String> common=new TreeMap<>();for(int n:REQUEST)common.put(n,m.text(n));
        common.put(3,"000000");common.put(4,String.format(Locale.ROOT,"%012d",Math.max(100,amount)));
        NapasRetailProfile.validateRequest(IsoMessage.text("0200",common,m.secondaryBitmap()));
        if(reversal&&m.text(15)==null)bad("LAB_SETTLEMENT_DATE");
        if(reversal&&(m.text(90)==null||!m.text(90).matches("0200[0-9]{38}")||!m.text(90).endsWith("00000000000")))bad("LAB_ORIGINAL_DATA");
    }
    public static void validateResponse(IsoMessage request,IsoMessage response){
        new NapasCodec().encodeBody(response);
        if(!("0420".equals(request.mti())?"0430":"0210").equals(response.mti()))bad("LAB_RESPONSE_MTI");
        var allowed=Set.of(2,3,4,5,7,9,11,12,13,15,18,32,37,38,39,41,49,50,54,63,102);
        for(int n:response.fields().keySet())if(!allowed.contains(n))bad("LAB_RESPONSE_FIELD");
        for(int n:new int[]{2,3,4,7,11,12,13,18,32,37,41,49})if(!Objects.equals(request.text(n),response.text(n)))bad("LAB_ECHO");
        for(int n:new int[]{5,9,15,39,50,63,102})if(response.text(n)==null||response.text(n).isBlank())bad("LAB_RESPONSE_MISSING");
        if(!request.text(4).equals(response.text(5))||!"00000001".equals(response.text(9))||!"704".equals(response.text(50)))bad("LAB_SETTLEMENT");
        if("00".equals(response.text(39))&&(response.text(38)==null||response.text(38).isBlank()))bad("LAB_AUTHORIZATION");
        if("0420".equals(request.mti())&&request.text(15)!=null&&!Objects.equals(request.text(15),response.text(15)))bad("LAB_SETTLEMENT_DATE_ECHO");
        if("0210".equals(response.mti())&&"010000".equals(request.text(3))){
            String balances=response.text(54);
            if(balances==null||("00".equals(response.text(39))?!balances.matches("(?:[0-9]{7}[CD](?:[0-9]{12}|E[0-9]{11})){2}"):!balances.equals("0".repeat(40))))bad("LAB_CASH_BALANCES");
        }
        // DE54 được đánh giá riêng sau kết quả tài chính, không biến số dư hỏng thành timeout.
    }
    private static void bad(String code){throw new IllegalArgumentException(code);}
    private AcqIsoLabProfile(){}
}
