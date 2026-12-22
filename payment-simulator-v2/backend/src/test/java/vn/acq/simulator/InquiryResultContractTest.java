package vn.acq.simulator;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import vn.acq.simulator.integration.iso8583.InquiryResultParser;

class InquiryResultContractTest {
    static final String TRAILER=" ".repeat(20)+"0000000012340000;";
    static String row(String date,String description,String direction,String balance) { return date+" "+description+direction+" 000000010000 "+balance+"\r"; }
    @Test void balanceReturnsOnlyAvailableAndDoesNotConvertInvalidIntoZero() {
        var parser=new InquiryResultParser();
        assertEquals("123",parser.balance(true,"0002704C0000000123000001704C000000020000").availableBalanceMinor());
        assertEquals("-123",parser.balance(true,"0002704D0000000123000001704C000000020000").availableBalanceMinor());
        assertEquals("NOT_AVAILABLE",parser.balance(false,null).status());
        for(String bad:List.of("","0002704C0000000123010001704C000000020000","0001704C0000000123000002704C000000020000")) {
            var r=parser.balance(true,bad);assertEquals("INVALID",r.status());assertNull(r.availableBalanceMinor());
        }
        assertEquals("OVERFLOW",parser.balance(true,"0002704CE000000000000001704C000000020000").status());
    }
    @Test void statementPreservesIssuerOrderDescriptionSignsCrTrailerAndTenRowLimit() {
        var parser=new InquiryResultParser();String line=row("261210","POS","D","000000012300");
        var result=parser.statement(true,line+row("261209","ATM","C","000000022300")+TRAILER);
        assertEquals("VALID",result.status());assertEquals("POS",result.rows().getFirst().description());assertEquals("D",result.rows().getFirst().direction());
        assertEquals("100",result.rows().getFirst().amountMinor());assertEquals("123",result.rows().getFirst().balanceMinor());assertEquals("123400",result.availableBalanceMinor());
        assertEquals("VALID",parser.statement(true,line.repeat(10)+TRAILER).status());
        for(String bad:List.of(line.repeat(11)+TRAILER,line.replace('\r','\n')+TRAILER,line+TRAILER.replace(';','\r'),row("261332","POS","D","000000012300")+TRAILER))assertEquals("INVALID",parser.statement(true,bad).status());
        var overflow=parser.statement(true,row("261210","POS","D","E00000000000")+TRAILER);
        assertEquals("OVERFLOW",overflow.status());assertNull(overflow.rows().getFirst().balanceMinor());
        assertEquals("BLOCKED_EMPTY",parser.statement(true,TRAILER).status());assertNull(parser.statement(true,TRAILER).availableBalanceMinor());
        assertEquals("NOT_AVAILABLE",parser.statement(false,null).status());
    }
}
