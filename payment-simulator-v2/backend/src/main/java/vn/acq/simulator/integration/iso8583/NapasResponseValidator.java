package vn.acq.simulator.integration.iso8583;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.acq.simulator.integration.iso8583.codec.*;
import vn.acq.simulator.integration.iso8583.dto.*;
import vn.acq.simulator.journal.service.SafeIsoFields;
import vn.acq.simulator.transaction.dto.InquiryResult;
import vn.acq.simulator.transaction.port.ValidatedResponse;

/** NAPAS simulator echo contract; không áp settlement hoặc authorization rules riêng Go. */
@Component
public final class NapasResponseValidator {
    private static final List<Integer> REQUIRED=List.of(3,4,7,11,32,37,41,49);
    private static final List<Integer> OPTIONAL=List.of(12,13,18);
    private final SecretKeySpec key;
    private final NapasResponseCodeCatalog codes=new NapasResponseCodeCatalog();
    private final InquiryResultParser parser=new InquiryResultParser();
    public NapasResponseValidator(@Value("${acq.card-key}") String base64Key) {
        byte[] bytes=null;
        try { bytes=Base64.getDecoder().decode(base64Key);if(bytes.length!=32)throw new IllegalArgumentException();key=new SecretKeySpec(bytes,"HmacSHA256"); }
        catch(RuntimeException invalid) { throw new IllegalStateException("V2_CARD_KEY must contain a Base64 AES-256 key"); }
        finally { if(bytes!=null)Arrays.fill(bytes,(byte)0); }
    }
    public RequestContext prepare(UUID transactionId,String type,IsoMessage request) {
        if(transactionId==null || !("REVERSAL".equals(type)?"0420":"0200").equals(request.mti()))throw invalid();
        String processing=switch(type) {case "RETAIL"->"000000";case "CASH"->"010000";case "BALANCE_INQUIRY"->"300000";case "MINI_STATEMENT"->"350000";case "REVERSAL"->request.text(3);default->throw invalid();};
        if(!Objects.equals(processing,request.text(3)) || "REVERSAL".equals(type) && !Set.of("000000","010000").contains(processing))throw invalid();
        var echoes=new TreeMap<Integer,String>();
        for(int n:REQUIRED)echoes.put(n,Objects.requireNonNull(request.text(n)));
        for(int n:OPTIONAL)if(request.text(n)!=null)echoes.put(n,request.text(n));
        return new RequestContext(transactionId,type,"0420".equals(request.mti())?"0430":"0210",echoes,panProof(request.text(2)));
    }
    public ValidatedResponse validate(RequestContext context,IsoMessage response) {
        try {
            boolean inquiry="0210".equals(response.mti()) && Set.of("300000","350000").contains(Objects.toString(response.text(3),""));
            if(inquiry)new NapasCodec().encodeLabInquiryResponse(response);else new NapasCodec().encodeBody(response);
            if(!context.expectedMti().equals(response.mti()) || response.text(39)==null || !response.text(39).matches("[0-9]{2}")
                    || !same(context.panProof(),panProof(response.text(2))))throw invalid();
            for(int n:REQUIRED)if(!Objects.equals(context.echoes().get(n),response.text(n)))throw invalid();
            for(int n:OPTIONAL)if(response.text(n)!=null && !Objects.equals(context.echoes().get(n),response.text(n)))throw invalid();
            var mapping=codes.resolve(response.mti(),response.text(39));InquiryResult result=null;
            boolean approved=mapping.outcome()==ValidatedResponse.Outcome.APPROVED;
            if("BALANCE_INQUIRY".equals(context.transactionType()))result=parser.balance(approved,response.text(54));
            if("MINI_STATEMENT".equals(context.transactionType()))result=parser.statement(approved,response.text(48));
            var rawFields=new TreeMap<String,String>();response.fields().forEach((n,v)-> { if(v instanceof IsoMessage.Text t)rawFields.put(n.toString(),t.value()); });
            var safe=SafeIsoFields.redact(rawFields);
            String fingerprint=ResponseFingerprint.of(new NormalizedResponse(response.mti(),response.text(39),mapping.outcome(),safe,result));
            return new ValidatedResponse(context.transactionId(),response.text(11),response.text(37),response.mti(),response.text(39),mapping.outcome(),result,safe,fingerprint);
        } catch(RuntimeException failure) { throw invalid(); }
    }
    private String panProof(String pan) {
        if(pan==null || !pan.matches("[0-9]{12,19}"))throw invalid();
        try { var mac=Mac.getInstance("HmacSHA256");mac.init(key);return HexFormat.of().formatHex(mac.doFinal(("acq-v2/napas/pan-proof/v1\0"+pan).getBytes(StandardCharsets.US_ASCII))); }
        catch(GeneralSecurityException failed) { throw new IllegalStateException("PAN_PROOF_UNAVAILABLE"); }
    }
    private boolean same(String left,String right) { return left!=null && right!=null && MessageDigest.isEqual(left.getBytes(StandardCharsets.US_ASCII),right.getBytes(StandardCharsets.US_ASCII)); }
    private IllegalArgumentException invalid() { return new IllegalArgumentException("NAPAS_RESPONSE_INVALID"); }
}
