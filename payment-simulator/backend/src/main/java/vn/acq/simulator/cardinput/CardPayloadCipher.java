package vn.acq.simulator.cardinput;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CardPayloadCipher {
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public CardPayloadCipher(@Value("${acq.card-input-secret:${acq.jwt-secret}}") String secret) {
        try {
            if(secret.getBytes(StandardCharsets.UTF_8).length<32) throw new IllegalArgumentException();
            // Khóa mã hóa có ngữ cảnh riêng; không dùng trực tiếp khóa ký JWT làm khóa AES.
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            key=new SecretKeySpec(mac.doFinal("acq/card-input/aes-gcm/v1".getBytes(StandardCharsets.UTF_8)),"AES");
        } catch(Exception e) { throw new IllegalStateException("Không khởi tạo được khóa bảo vệ dữ liệu thẻ"); }
    }
    public byte[] encrypt(String payload,String context) {
        try {
            byte[] nonce=new byte[12]; random.nextBytes(nonce);
            var cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,nonce));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted=cipher.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(nonce.length+encrypted.length).put(nonce).put(encrypted).array();
        } catch(Exception e) { throw new IllegalStateException("Không mã hóa được dữ liệu thẻ"); }
    }
    public String decrypt(byte[] encrypted,String context) {
        try {
            var cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Arrays.copyOfRange(encrypted,0,12)));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Arrays.copyOfRange(encrypted,12,encrypted.length)),StandardCharsets.UTF_8);
        } catch(Exception e) { throw new IllegalStateException("Không đọc được dữ liệu thẻ đã bảo vệ"); }
    }
}
