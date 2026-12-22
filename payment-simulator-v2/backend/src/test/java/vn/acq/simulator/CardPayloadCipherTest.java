package vn.acq.simulator;

import java.util.UUID;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.card.crypto.CardPayloadCipher;
import vn.acq.simulator.transaction.port.CardWireData;
import static org.junit.jupiter.api.Assertions.*;

class CardPayloadCipherTest {
    static String key() { byte[] key=new byte[32];new java.security.SecureRandom().nextBytes(key);return Base64.getEncoder().encodeToString(key); }
    @Test void randomizedAuthenticatedEncryptionBindsPayloadToCardId() {
        var cipher=new CardPayloadCipher(key());UUID id=UUID.randomUUID();
        var data=new CardWireData("9999990000000014","2912","9999990000000014=291210100000000000");
        byte[] first=cipher.encrypt(id,data),second=cipher.encrypt(id,data);
        assertFalse(java.util.Arrays.equals(first,second));
        assertEquals(data.pan(),cipher.decrypt(id,first).pan());
        assertFalse(new String(first,java.nio.charset.StandardCharsets.ISO_8859_1).contains(data.pan()));
        assertThrows(RuntimeException.class, () -> cipher.decrypt(UUID.randomUUID(),first));
        first[first.length-1]^=1;
        assertThrows(RuntimeException.class, () -> cipher.decrypt(id,first));
        assertFalse(data.toString().contains(data.pan()));
    }
    @Test void refusesMissingKeyAndDamagedPayload() {
        assertThrows(IllegalStateException.class, () -> new CardPayloadCipher(""));
        assertThrows(IllegalStateException.class, () -> new CardPayloadCipher("not-a-key"));
        var cipher=new CardPayloadCipher(key());
        assertThrows(RuntimeException.class, () -> cipher.decrypt(UUID.randomUUID(),new byte[]{1,2,3}));
    }
}
