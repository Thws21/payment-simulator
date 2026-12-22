package vn.acq.simulator;

import org.junit.jupiter.api.Test;
import vn.acq.simulator.auth.service.PasswordPolicy;
import vn.acq.simulator.config.PasswordConfiguration;
import static org.junit.jupiter.api.Assertions.*;

class PasswordPolicyV2Test {
    @Test void acceptsPrintableAsciiWithoutRequiringCharacterGroups() {
        for(String value:new String[]{"abcdefgh","ABCDEFGH","12345678","!!!!!!!!","a".repeat(128)})
            assertDoesNotThrow(() -> PasswordPolicy.validate(value));
        for(String value:new String[]{"short","a".repeat(129),"abc defg","abc\tdefg","mậtkhẩu123","abcd😀123","abcd\u007f123"})
            assertThrows(RuntimeException.class, () -> PasswordPolicy.validate(value));
        assertThrows(RuntimeException.class, () -> PasswordPolicy.validate(null));
    }
    @Test void pbkdf2DoesNotTruncateAfter72BytesAndUsesSalt() {
        var encoder=new PasswordConfiguration().passwordEncoder();
        String a="a".repeat(120)+"12345678", b="a".repeat(120)+"12345679";
        String hash=encoder.encode(a);
        assertTrue(hash.startsWith("{pbkdf2@SpringSecurity_v5_8}"));
        assertTrue(encoder.matches(a,hash)); assertFalse(encoder.matches(b,hash));
        assertNotEquals(hash,encoder.encode(a));
    }
}
