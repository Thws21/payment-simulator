package vn.acq.simulator.integration.iso8583;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.integration.iso8583.dto.TransactionWireContext;
import vn.acq.simulator.transaction.port.CardWireData;

/** Một nhánh NAPAS_SIMULATOR_V1, VND, thẻ từ và bypass PIN/MAC. Không routing hoặc fallback lab. */
@Component
public final class NapasTransactionProfile {
    public static String midForWire(String mid) {
        if(mid==null || !mid.matches("[ -~]{1,15}")) throw new IllegalArgumentException("INVALID_MERCHANT_ID");
        return mid+" ".repeat(15-mid.length());
    }
    public IsoMessage build(TransactionWireContext context,CardWireData card) {
        try { return buildChecked(context,card); }
        catch(RuntimeException invalid) { throw new IllegalArgumentException("NAPAS_REQUEST_CONTEXT_INVALID"); }
    }
    private IsoMessage buildChecked(TransactionWireContext c,CardWireData card) {
        Objects.requireNonNull(c);Objects.requireNonNull(c.iso());Objects.requireNonNull(c.terminal());
        var iso=c.iso();boolean reversal="REVERSAL".equals(c.transactionType());
        if(!"NAPAS_SIMULATOR_V1".equals(iso.profile()) || !(reversal?"0420":"0200").equals(iso.mti())
                || !iso.stan().matches("[0-9]{6}") || !iso.rrn().matches("[0-9]{12}") || !iso.acquirerId().matches("[0-9]{1,11}"))bad();
        dates(iso.transmissionDateTime(),iso.localTime(),iso.localDate());
        if(card==null || !card.pan().matches("(?:999999[0-9]{10}|9704[0-9]{15})") || !card.expiryYymm().matches("[0-9]{4}")
                || !card.track2().matches("[0-9]+=[0-9]+") || !card.track2().startsWith(card.pan()+"="+card.expiryYymm()))bad();
        int expiryMonth=Integer.parseInt(card.expiryYymm().substring(2));if(expiryMonth<1 || expiryMonth>12)bad();
        Map<Integer,String> f=new TreeMap<>();f.put(2,card.pan());f.put(7,iso.transmissionDateTime());f.put(11,iso.stan());
        if(reversal) {
            var original=c.originalFields();
            for(int n:new int[]{3,4,12,13,18,32,37,41,42,43,49})f.put(n,Objects.requireNonNull(original.get(n)));
            if(!Set.of("000000","010000").contains(f.get(3)) || !iso.processingCode().equals(f.get(3)) || !"704".equals(f.get(49))
                    || c.amountMinor()==null || !wireAmount(c.amountMinor()).equals(f.get(4)) || !iso.rrn().equals(f.get(37)) || !iso.acquirerId().equals(f.get(32)))bad();
            dates(original.get(7),f.get(12),f.get(13));
            if(!original.get(11).matches("[0-9]{6}") || iso.stan().equals(original.get(11)) && iso.transmissionDateTime().equals(original.get(7)))bad();
            f.put(90,"0200"+original.get(11)+original.get(7)+"0".repeat(11-f.get(32).length())+f.get(32)+"00000000000");
            // Chỉ giữ giá trị thật từ phản hồi gốc, không tự tạo settlement/authorization từ fixture.
            for(int n:new int[]{5,6,9,10,38,50,51,63})if(c.originalResponseFields().containsKey(n))f.put(n,c.originalResponseFields().get(n));
        } else {
            String processing=switch(c.transactionType()) {case "RETAIL"->"000000";case "CASH"->"010000";case "BALANCE_INQUIRY"->"300000";case "MINI_STATEMENT"->"350000";default->throw new IllegalArgumentException();};
            if(!processing.equals(iso.processingCode()))bad();
            boolean inquiry=Set.of("BALANCE_INQUIRY","MINI_STATEMENT").contains(c.transactionType());
            if(inquiry && c.amountMinor()!=null)bad();
            f.put(3,processing);f.put(4,inquiry?"000000000000":wireAmount(c.amountMinor()));
            f.put(12,iso.localTime());f.put(13,iso.localDate());f.put(14,card.expiryYymm());
            if("RETAIL".equals(c.transactionType()))f.put(15,iso.localDate());
            f.put(18,c.terminal().mcc());f.put(22,"022");f.put(25,"00");f.put(32,iso.acquirerId());f.put(35,card.track2());
            String mid="POS".equals(c.terminal().terminalType())?midForWire(Objects.requireNonNull(c.terminal().merchant()).mid()):c.terminal().acceptorId();
            String location=c.terminal().location();if(location==null || !location.matches("[ -~]{1,40}"))bad();
            f.put(37,iso.rrn());f.put(41,c.terminal().tid());f.put(42,mid);f.put(43,location+" ".repeat(40-location.length()));f.put(49,"704");
        }
        var request=IsoMessage.text(iso.mti(),f,reversal);new NapasCodec().encodeBody(request);return request;
    }
    private static String wireAmount(Long amount) {
        if(amount==null || amount<1 || amount>9_999_999_999L)throw new IllegalArgumentException();
        return String.format(Locale.ROOT,"%012d",amount*100);
    }
    private static void dates(String transmission,String time,String date) {
        if(transmission==null || !transmission.matches("[0-9]{10}") || time==null || !time.matches("[0-9]{6}") || date==null || !date.matches("[0-9]{4}"))bad();
        for(String md:List.of(transmission.substring(0,4),date))MonthDay.of(Integer.parseInt(md.substring(0,2)),Integer.parseInt(md.substring(2)));
        for(String t:List.of(transmission.substring(4),time))LocalTime.of(Integer.parseInt(t.substring(0,2)),Integer.parseInt(t.substring(2,4)),Integer.parseInt(t.substring(4)));
    }
    private static void bad() { throw new IllegalArgumentException(); }
}
