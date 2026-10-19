package vn.acq.simulator;

import vn.acq.simulator.auth.PasswordPolicy;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class PasswordPolicyTest {
    @Test void acceptsAsciiAndLengthBoundaries() {
        assertThat(PasswordPolicy.valid("A1!" + "a".repeat(5))).isTrue();
        assertThat(PasswordPolicy.valid("A1!" + "a".repeat(17))).isTrue();
    }
    @Test void rejectsMissingRequiredCharactersWhitespaceAndAccents() {
        for (String value : new String[]{"a1!" + "a".repeat(9), "Aaa!" + "a".repeat(9),
                "A1" + "a".repeat(10), "A1!" + "a".repeat(4), "A1!" + "a".repeat(18),
                "Example123! ", " Example123!", "Example 123!", "Example123!\t",
                "Example123!\n", "Mậtkhẩu123!A", "Example123!😀"}) {
            assertThat(PasswordPolicy.valid(value)).as("Sai định dạng mật khẩu").isFalse();
        }
        assertThat(PasswordPolicy.valid(null)).isFalse();
    }
}
