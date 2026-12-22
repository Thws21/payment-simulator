package vn.acq.simulator;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.integration.iso8583.*;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.integration.iso8583.dto.*;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.port.ValidatedResponse.Outcome;

/** Local adapter + PostgreSQL contracts only; no financial peer golden vector or real NAPAS I/O. */
class NapasV2IntegrationTest extends TransactionDatabaseTest {
    final NapasResponseValidator validator=new NapasResponseValidator(KEY);
    final NapasMessageAdapter adapter=new NapasMessageAdapter(new NapasTransactionProfile(),validator);
    NapasMessageAdapter.PreparedExchange prepare(UUID id) {
        var view=queries.detail(tester,id,Locale.ENGLISH);
        var cardData=new vn.acq.simulator.transaction.port.CardWireData(CardDatabaseTest.PAN,CardDatabaseTest.EXPIRY,CardDatabaseTest.TRACK);
        return adapter.prepare(id,new TransactionWireContext(view.transactionType(),view.amountMinor()==null?null:Long.valueOf(view.amountMinor()),view.isoContext(),view.transactionSnapshot().terminal(),Map.of(),Map.of()),cardData);
    }
    Map<Integer,String> responseFields(NapasMessageAdapter.PreparedExchange exchange,String rc) {
        var request=new NapasCodec().decodeBody(exchange.message().body());var f=new TreeMap<Integer,String>();
        for(int n:new int[]{2,3,4,7,11,32,37,41,49})f.put(n,request.text(n));f.put(39,rc);return f;
    }
    @Test void response68And91AreReceivedDeclinesNotLocalTimeouts() {
        for(String rc:List.of("68","91","97")) {
            UUID id=create(retail());var prepared=prepare(id);var claim=lifecycle.claim(id).orElseThrow();
            assertTrue(lifecycle.beginSend(id,claim.dispatchToken(),prepared.safeFields(),START));
            byte[] wire=new NapasCodec().encodeBody(IsoMessage.text("0210",responseFields(prepared,rc),false));
            lifecycle.apply(id,adapter.receive(prepared.context(),wire),START.plusSeconds(1));
            var detail=queries.detail(tester,id,Locale.ENGLISH);
            assertEquals("RESPONSE_RECEIVED",detail.deliveryStatus());assertNull(detail.timedOutAt());assertEquals(rc,detail.responseCode());
            assertEquals(rc.equals("97")?"UNKNOWN":"DECLINED",detail.businessOutcome());assertEquals(rc.equals("97")?"REQUIRED":"NONE",detail.reviewStatus());
            assertFalse(prepared.safeFields().toString().contains(CardDatabaseTest.PAN));assertFalse(prepared.safeFields().toString().contains(CardDatabaseTest.TRACK));
        }
    }
    @Test void approvedInquiryPayloadQualityDoesNotTurnApprovalIntoTimeoutAndDuplicateDoesNotReplacePrimary() {
        UUID id=create(new CreateTransactionRequest("BALANCE_INQUIRY",pos,card,null));var prepared=prepare(id);var token=lifecycle.claim(id).orElseThrow().dispatchToken();
        assertTrue(lifecycle.beginSend(id,token,prepared.safeFields(),START));
        var f=responseFields(prepared,"00");f.put(54,"malformed");
        byte[] wire=new NapasCodec().encodeLabInquiryResponse(IsoMessage.text("0210",f,false));
        var validated=adapter.receive(prepared.context(),wire);assertEquals(Outcome.APPROVED,validated.outcome());assertEquals("INVALID",validated.inquiry().status());
        lifecycle.apply(id,validated,START.plusSeconds(1));lifecycle.apply(id,adapter.receive(prepared.context(),wire),START.plusSeconds(2));
        var detail=queries.detail(tester,id,Locale.ENGLISH);assertEquals("APPROVED",detail.businessOutcome());assertEquals("REQUIRED",detail.reviewStatus());
        assertEquals("RESPONSE_RECEIVED",detail.deliveryStatus());assertTrue(detail.timeline().stream().anyMatch(e->e.eventType().equals("RESPONSE_DUPLICATE")));
        f.put(54,"0002704C0000000123000001704C000000020000");
        lifecycle.apply(id,adapter.receive(prepared.context(),new NapasCodec().encodeLabInquiryResponse(IsoMessage.text("0210",f,false))),START.plusSeconds(3));
        assertEquals("INVALID",queries.detail(tester,id,Locale.ENGLISH).resultData().status());
        assertTrue(queries.detail(tester,id,Locale.ENGLISH).timeline().stream().anyMatch(e->e.eventType().equals("RESPONSE_CONFLICT")));
    }
    @Test void miniStatementUsesIssuerRowsAndMissingOrEmptyDataRequiresReview() {
        UUID id=create(new CreateTransactionRequest("MINI_STATEMENT",atm,card,null));var prepared=prepare(id);var token=lifecycle.claim(id).orElseThrow().dispatchToken();
        assertTrue(lifecycle.beginSend(id,token,prepared.safeFields(),START));
        var f=responseFields(prepared,"00");f.put(48,InquiryResultContractTest.row("261210","ATM","D","000000012300")+InquiryResultContractTest.TRAILER);
        var response=adapter.receive(prepared.context(),new NapasCodec().encodeLabInquiryResponse(IsoMessage.text("0210",f,false)));
        lifecycle.apply(id,response,START.plusSeconds(1));
        var data=(InquiryResult.Statement)queries.detail(tester,id,Locale.ENGLISH).resultData();
        assertEquals("VALID",data.status());assertEquals(1,data.rows().size());assertEquals("ATM",data.rows().getFirst().description());
        f.put(48,InquiryResultContractTest.TRAILER);assertEquals("BLOCKED_EMPTY",adapter.receive(prepared.context(),new NapasCodec().encodeLabInquiryResponse(IsoMessage.text("0210",f,false))).inquiry().status());
        f.remove(48);assertEquals("INVALID",adapter.receive(prepared.context(),new NapasCodec().encodeLabInquiryResponse(IsoMessage.text("0210",f,false))).inquiry().status());
    }
}
