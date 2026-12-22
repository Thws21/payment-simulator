package vn.acq.simulator.card.crypto;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.acq.simulator.common.api.ApiException;
import vn.acq.simulator.transaction.port.CardWireData;

@Component
public class CardPayloadCipher {
    private static final int NONCE_BYTES=12;
    private final SecretKeySpec key;
    private final SecureRandom random=new SecureRandom();
    private final ObjectMapper json=new ObjectMapper();
    public CardPayloadCipher(@Value("${acq.card-key}") String base64Key) {
        byte[] decoded=null;
        try {
            decoded=Base64.getDecoder().decode(base64Key);
            if(decoded.length!=32) throw new IllegalArgumentException();
            key=new SecretKeySpec(decoded,"AES");
        } catch(RuntimeException error) { throw new IllegalStateException("V2_CARD_KEY must contain a Base64 AES-256 key"); }
        finally { if(decoded!=null) Arrays.fill(decoded,(byte)0); }
    }
    private byte[] aad(UUID id) { return ("test-card:v2:"+id).getBytes(StandardCharsets.US_ASCII); }
    public byte[] encrypt(UUID id,CardWireData data) {
        byte[] plain=null;
        try {
            byte[] nonce=new byte[NONCE_BYTES];random.nextBytes(nonce);
            plain=json.writeValueAsBytes(Map.of("pan",data.pan(),"expiryYymm",data.expiryYymm(),"track2",data.track2()));
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,nonce));cipher.updateAAD(aad(id));
            byte[] encrypted=cipher.doFinal(plain);
            return ByteBuffer.allocate(nonce.length+encrypted.length).put(nonce).put(encrypted).array();
        } catch(Exception error) { throw new ApiException("INTERNAL_ERROR"); }
        finally { if(plain!=null) Arrays.fill(plain,(byte)0); }
    }
    public CardWireData decrypt(UUID id,byte[] payload) {
        byte[] plain=null;
        try {
            if(payload==null || payload.length<NONCE_BYTES+16 || payload.length>4096) throw new IllegalArgumentException();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Arrays.copyOf(payload,NONCE_BYTES)));cipher.updateAAD(aad(id));
            plain=cipher.doFinal(payload,NONCE_BYTES,payload.length-NONCE_BYTES);
            var fields=json.readTree(plain);
            for(String field:java.util.List.of("pan","expiryYymm","track2")) if(!fields.path(field).isTextual()) throw new IllegalArgumentException();
            return new CardWireData(fields.path("pan").textValue(),fields.path("expiryYymm").textValue(),fields.path("track2").textValue());
        } catch(Exception error) { throw new ApiException("INTERNAL_ERROR"); }
        finally { if(plain!=null) Arrays.fill(plain,(byte)0); }
    }
}
