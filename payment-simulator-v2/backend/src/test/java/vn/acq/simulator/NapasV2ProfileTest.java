package vn.acq.simulator;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.integration.iso8583.*;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.integration.iso8583.dto.*;
import vn.acq.simulator.transaction.dto.IsoContextView;
import vn.acq.simulator.transaction.port.CardWireData;
import vn.acq.simulator.terminal.dto.TerminalSnapshot;

class NapasV2ProfileTest {
    @Test void reversalCrossesFramedTcpAndValidatesAckAndDecline() throws Exception {
        try (var peer = new NapasTestPeer()) {
            peer.connect();
            peer.signon();
            var validator = new NapasResponseValidator(Base64.getEncoder().encodeToString(new byte[32]));
            var adapter = new NapasMessageAdapter(new NapasTransactionProfile(), validator);
            var original = texts(purchase("RETAIL"));
            for (int de : new int[]{2,14,35}) original.remove(de);
            original.put(11, "000001");
            for (String rc : List.of("00", "94")) {
                var exchange = adapter.prepare(UUID.randomUUID(), context("REVERSAL", original, Map.of()), CARD);
                var evidence = peer.manager.send(exchange.message(), new vn.acq.simulator.transaction.port.SendCallbacks() {
                    public void beforeWrite() {}
                    public void afterWrite() {}
                });
                assertEquals(vn.acq.simulator.transaction.port.TransactionTransport.WriteState.WRITTEN, evidence.state());
                var request = peer.read();
                assertEquals("0420", request.mti());
                assertNotNull(request.text(90));
                var fields = new TreeMap<Integer,String>();
                for (int de : new int[]{2,3,4,7,11,32,37,41,49}) fields.put(de, request.text(de));
                fields.put(39, rc);
                peer.events.clear();
                peer.peer.getOutputStream().write(new NapasCodec().encodeFrame(IsoMessage.text("0430", fields, false)));
                peer.peer.getOutputStream().flush();
                NapasTestPeer.await(() -> peer.events.stream().anyMatch(v -> v instanceof vn.acq.simulator.integration.napas.NapasConnectionManager.InboundFrame));
                var frame = (vn.acq.simulator.integration.napas.NapasConnectionManager.InboundFrame) peer.events.stream()
                    .filter(v -> v instanceof vn.acq.simulator.integration.napas.NapasConnectionManager.InboundFrame).findFirst().orElseThrow();
                assertEquals(rc.equals("00") ? vn.acq.simulator.transaction.port.ValidatedResponse.Outcome.ACKNOWLEDGED
                    : vn.acq.simulator.transaction.port.ValidatedResponse.Outcome.REJECTED,
                    adapter.receive(exchange.context(), frame.body()).outcome());
            }
        }
    }
    @Test void shortPosMidIsRightPaddedOnWireAndRetainedInReversal() {
        for(String mid:List.of("4","48434","MERCHANT0000001","48434          ")) {
            var merchant=new vn.acq.simulator.merchant.dto.MerchantSnapshot(UUID.randomUUID(),mid,"Shop","5411",true);
            var terminal=new TerminalSnapshot(UUID.randomUUID(),"POS","POS","POS00001",merchant,null,null,"5411","Hanoi");
            for(String type:List.of("RETAIL","BALANCE_INQUIRY")) {
                var c=context(type,Map.of(),Map.of());var profile=new NapasTransactionProfile();
                var request=profile.build(new TransactionWireContext(type,c.amountMinor(),c.iso(),terminal,Map.of(),Map.of()),CARD);
                String expected=mid+" ".repeat(15-mid.length());
                assertEquals(expected,request.text(42));assertEquals(15,request.text(42).length());
                assertEquals(expected,new NapasCodec().decodeBody(new NapasCodec().encodeBody(request)).text(42));
                assertEquals(mid,merchant.mid());
                if("RETAIL".equals(type)) {
                    var original=texts(request);for(int n:new int[]{2,14,35})original.remove(n);original.put(11,"000001");
                    var reversalContext=context("REVERSAL",original,Map.of());
                    var reversal=profile.build(new TransactionWireContext("REVERSAL",c.amountMinor(),reversalContext.iso(),terminal,original,Map.of()),CARD);
                    assertEquals(expected,reversal.text(42));
                }
            }
        }
    }
    // Synthetic values only. Assertions below establish local source contracts, not peer golden vectors.
    static final CardWireData CARD=new CardWireData("9999990000000012","2912","9999990000000012=291210100000000");
    static final TerminalSnapshot TERMINAL=new TerminalSnapshot(UUID.randomUUID(),"ATM","Fixture","ATM00001",null,"Operator","ACCEPTOR0000001","6011","ACQ FIXTURE                             ");
    static TransactionWireContext context(String type,Map<Integer,String> original,Map<Integer,String> response) {
        return new TransactionWireContext(type,Set.of("BALANCE_INQUIRY","MINI_STATEMENT").contains(type)?null:123L,
            new IsoContextView("NAPAS_SIMULATOR_V1","999999","000123","634400000123","REVERSAL".equals(type)?"0420":"0200",
                switch(type) {case "CASH"->"010000";case "BALANCE_INQUIRY"->"300000";case "MINI_STATEMENT"->"350000";default->"000000";},
                "1210000000","070000","1210",5000),TERMINAL,original,response);
    }
    static IsoMessage purchase(String type) { return new NapasTransactionProfile().build(context(type,Map.of(),Map.of()),CARD); }
    static Map<Integer,String> texts(IsoMessage message) { var map=new TreeMap<Integer,String>();message.fields().keySet().forEach(n->map.put(n,message.text(n)));return map; }
    @Test void allFourOperationsUseCurrentSimulatorFieldsAndVndWireExponent() {
        for(String type:List.of("RETAIL","CASH","BALANCE_INQUIRY","MINI_STATEMENT")) {
            var request=purchase(type);var f=request.fields().keySet();
            assertEquals("0200",request.mti());assertFalse(request.secondaryBitmap());
            assertEquals(context(type,Map.of(),Map.of()).iso().processingCode(),request.text(3));
            assertEquals(Set.of("RETAIL","CASH").contains(type)?"000000012300":"000000000000",request.text(4));
            assertEquals("022",request.text(22));assertEquals("704",request.text(49));
            assertEquals(type.equals("RETAIL"),f.contains(15));
            if(type.equals("RETAIL"))assertEquals(request.text(13),request.text(15));
            assertTrue(Collections.disjoint(f,Set.of(23,52,55,64,128)));
            assertEquals(request,new NapasCodec().decodeBody(new NapasCodec().encodeBody(request)));
        }
    }
    @Test void reversalUsesOriginalContextAndNewNetworkReferencesWithoutLabOnlyFields() {
        var original=texts(purchase("RETAIL"));original.remove(2);original.remove(14);original.remove(35);
        original.put(7,"1209235959");original.put(11,"999998");original.put(12,"065959");original.put(13,"1209");
        var context=context("REVERSAL",original,Map.of(63,"TRN0000000000001"));
        var profile=new NapasTransactionProfile();var reversal=profile.build(context,CARD);
        assertEquals("0420",reversal.mti());assertTrue(reversal.secondaryBitmap());
        for(int n:new int[]{3,4,12,13,18,32,37,41,42,43,49})assertEquals(original.get(n),reversal.text(n));
        assertEquals("1210000000",reversal.text(7));assertEquals("000123",reversal.text(11));
        assertEquals("020099999812092359590000099999900000000000",reversal.text(90));
        assertEquals(42,reversal.text(90).length());assertEquals("TRN0000000000001",reversal.text(63));
        assertTrue(Collections.disjoint(reversal.fields().keySet(),Set.of(14,15,22,25,35,52,55,64,128)));
        assertEquals(reversal,new NapasCodec().decodeBody(new NapasCodec().encodeBody(reversal)));
        var adapter=new NapasMessageAdapter(profile,new NapasResponseValidator(Base64.getEncoder().encodeToString(new byte[32])));
        assertEquals(reversal,new NapasCodec().decodeBody(adapter.prepare(UUID.randomUUID(),context,CARD).message().body()));
    }
    @Test void rejectsInconsistentContextInsteadOfGuessingOrPrintingCardData() {
        var c=context("CASH",Map.of(),Map.of());
        assertThrows(IllegalArgumentException.class,()->new NapasTransactionProfile().build(c,new CardWireData(CARD.pan(),"2913",CARD.track2())));
        assertThrows(IllegalArgumentException.class,()->new NapasTransactionProfile().build(context("REVERSAL",Map.of(),Map.of()),CARD));
        assertFalse(c.toString().contains(CARD.pan()));
    }
    @Test void posUsesMerchantMidAndPadsConfiguredLocationWithoutReadingLiveCatalog() {
        var merchant=new vn.acq.simulator.merchant.dto.MerchantSnapshot(UUID.randomUUID(),"MERCHANT0000001","Shop","5411",true);
        var terminal=new TerminalSnapshot(UUID.randomUUID(),"POS","POS","POS00001",merchant,null,null,"5411","Hanoi");
        var c=context("RETAIL",Map.of(),Map.of());
        var request=new NapasTransactionProfile().build(new TransactionWireContext(c.transactionType(),c.amountMinor(),c.iso(),terminal,Map.of(),Map.of()),CARD);
        assertEquals(merchant.mid(),request.text(42));assertEquals("Hanoi"+" ".repeat(35),request.text(43));assertEquals("5411",request.text(18));
    }
    @Test void reversalRetainsOptionalOriginalResponseValuesWithoutInventingMissingOnes() {
        var original=texts(purchase("CASH"));for(int n:new int[]{2,14,35})original.remove(n);original.put(11,"000001");
        var response=Map.of(5,"000000012300",9,"00000001",38,"ABC123",50,"704",63,"TRN0000000000001");
        var c=context("REVERSAL",original,response);var iso=c.iso();
        var cashIso=new IsoContextView(iso.profile(),iso.acquirerId(),iso.stan(),iso.rrn(),iso.mti(),"010000",iso.transmissionDateTime(),iso.localTime(),iso.localDate(),iso.responseTimeoutMs());
        var request=new NapasTransactionProfile().build(new TransactionWireContext(c.transactionType(),c.amountMinor(),cashIso,c.terminal(),original,response),CARD);
        response.forEach((n,value)->assertEquals(value,request.text(n)));assertNull(request.text(6));assertNull(request.text(10));assertNull(request.text(15));
    }
    @Test void newStanMayHaveSameDigitsOnAnotherUtcDayButMustUseNewNetworkReferenceTuple() {
        var original=texts(purchase("RETAIL"));for(int n:new int[]{2,14,35})original.remove(n);
        original.put(7,"1209000000");original.put(13,"1209");
        var profile=new NapasTransactionProfile();var reversal=profile.build(context("REVERSAL",original,Map.of()),CARD);
        assertEquals(original.get(11),reversal.text(11));assertNotEquals(original.get(7),reversal.text(7));
        original.put(7,"1210000000");assertThrows(IllegalArgumentException.class,()->profile.build(context("REVERSAL",original,Map.of()),CARD));
    }
}
