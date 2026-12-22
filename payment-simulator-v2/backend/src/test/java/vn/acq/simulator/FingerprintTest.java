package vn.acq.simulator;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.integration.iso8583.*;
import vn.acq.simulator.integration.iso8583.dto.*;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.transaction.dto.InquiryResult;
import vn.acq.simulator.transaction.port.ValidatedResponse.Outcome;

class FingerprintTest {
    @Test void canonicalKeyOrderAndNormalizedInquiryButNoPanTrackOrTransportMetadata() {
        var a=new LinkedHashMap<String,String>();a.put("39","00");a.put("4","000000000100");a.put("2",NapasV2ProfileTest.CARD.pan());a.put("35",NapasV2ProfileTest.CARD.track2());
        var b=new LinkedHashMap<String,String>();b.put("35","different");b.put("2","9999990000000099");b.put("4","000000000100");b.put("39","00");
        var balance=new InquiryResult.Balance("VALID","123");
        String first=ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,a,balance));
        assertEquals(first,ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,b,balance)));
        assertNotEquals(first,ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,a,new InquiryResult.Balance("VALID","124"))));
        b.put("38","ABC123");assertNotEquals(first,ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,b,balance)));
    }
    @Test void validatorRequiresMtiAllEchoesAndPanProofButNoGoSettlementFields() {
        var validator=new NapasResponseValidator(Base64.getEncoder().encodeToString(new byte[32]));
        var request=NapasV2ProfileTest.purchase("RETAIL");var context=validator.prepare(UUID.randomUUID(),"RETAIL",request);
        var fields=new TreeMap<Integer,String>();for(int n:new int[]{2,3,4,7,11,32,37,41,49})fields.put(n,request.text(n));fields.put(39,"00");fields.put(23,"001");
        var response=IsoMessage.text("0210",fields,false);var result=validator.validate(context,response);
        assertEquals(Outcome.APPROVED,result.outcome());assertTrue(result.safeFields().get("2").endsWith("0012"));assertFalse(context.toString().contains(request.text(2)));
        for(int n:new int[]{2,3,4,7,11,32,37,41,49}) {
            var bad=new TreeMap<>(fields);String value=fields.get(n);bad.put(n,(value.charAt(0)=='9'?"8":"9")+value.substring(1));
            assertThrows(IllegalArgumentException.class,()->validator.validate(context,IsoMessage.text("0210",bad,false)),"DE"+n);
        }
        assertThrows(IllegalArgumentException.class,()->validator.validate(context,IsoMessage.text("0430",fields,false)));
        fields.put(39,"68");assertEquals(Outcome.DECLINED,validator.validate(context,IsoMessage.text("0210",fields,false)).outcome());
        fields.put(39,"97");assertEquals(Outcome.UNKNOWN,validator.validate(context,IsoMessage.text("0210",fields,false)).outcome());
        fields.put(39,"00");fields.put(12,"010101");assertThrows(IllegalArgumentException.class,()->validator.validate(context,IsoMessage.text("0210",fields,false)));
    }
    @Test void reversalAckIsNotRefundAndMatchesNewRequestNotOriginalStan() {
        var validator=new NapasResponseValidator(Base64.getEncoder().encodeToString(new byte[32]));
        var original=NapasV2ProfileTest.texts(NapasV2ProfileTest.purchase("RETAIL"));
        for(int n:new int[]{2,14,35})original.remove(n);original.put(11,"000001");original.put(7,"1209000000");
        var wire=NapasV2ProfileTest.context("REVERSAL",original,Map.of());
        var request=new NapasTransactionProfile().build(wire,NapasV2ProfileTest.CARD);
        var context=validator.prepare(UUID.randomUUID(),"REVERSAL",request);
        var fields=new TreeMap<Integer,String>();for(int n:new int[]{2,3,4,7,11,32,37,41,49})fields.put(n,request.text(n));
        for(String rc:List.of("00","94","05","98")) {
            fields.put(39,rc);var result=validator.validate(context,IsoMessage.text("0430",fields,false));
            assertEquals(rc.equals("00")?Outcome.ACKNOWLEDGED:rc.equals("94")?Outcome.REJECTED:Outcome.UNKNOWN,result.outcome());
            assertNull(result.inquiry());
        }
        fields.put(11,original.get(11));assertThrows(IllegalArgumentException.class,()->validator.validate(context,IsoMessage.text("0430",fields,false)));
        assertDoesNotThrow(()->new NapasMessageAdapter(new NapasTransactionProfile(),validator).prepare(UUID.randomUUID(),wire,NapasV2ProfileTest.CARD));
    }
    @Test void statementSemanticChangesAlterFingerprintButTransportDoesNotParticipate() {
        var parser=new InquiryResultParser();var fields=Map.of("39","00","11","000001");
        String first=ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,fields,
            parser.statement(true,InquiryResultContractTest.row("261210","ATM","D","000000012300")+InquiryResultContractTest.TRAILER)));
        for(String row:List.of(InquiryResultContractTest.row("261210","ATM","C","000000012300"),InquiryResultContractTest.row("261209","ATM","D","000000012300"),InquiryResultContractTest.row("261210","POS","D","000000012300"),InquiryResultContractTest.row("261210","ATM","D","000000012400"))) {
            assertNotEquals(first,ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,fields,parser.statement(true,row+InquiryResultContractTest.TRAILER))));
        }
    }
    @Test void invalidWireOrWrongOperationCannotProduceTrustedResponseContext() {
        var validator=new NapasResponseValidator(Base64.getEncoder().encodeToString(new byte[32]));var request=NapasV2ProfileTest.purchase("CASH");
        assertThrows(IllegalArgumentException.class,()->validator.prepare(UUID.randomUUID(),"BALANCE_INQUIRY",request));
        assertThrows(IllegalArgumentException.class,()->validator.prepare(UUID.randomUUID(),"UNSUPPORTED",request));
        var context=validator.prepare(UUID.randomUUID(),"CASH",request);var adapter=new NapasMessageAdapter(new NapasTransactionProfile(),validator);
        assertThrows(IllegalArgumentException.class,()->adapter.receive(context,new byte[9996]));
        assertThrows(IllegalArgumentException.class,()->adapter.receive(context,"02100000000000000000trailing".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
    }
    @Test void differentMalformedInquiryEvidenceMustNotBeCollapsedAsDuplicate() {
        var result=new InquiryResult.Balance("INVALID",null);
        String first=ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,Map.of("39","00","54","bad-one"),result));
        assertNotEquals(first,ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,Map.of("39","00","54","bad-two"),result)));
        String mini=ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,Map.of("39","00","48","bad-one"),new InquiryResult.Statement("INVALID",List.of(),null)));
        assertNotEquals(mini,ResponseFingerprint.of(new NormalizedResponse("0210","00",Outcome.APPROVED,Map.of("39","00","48","bad-two"),new InquiryResult.Statement("INVALID",List.of(),null))));
    }
}
