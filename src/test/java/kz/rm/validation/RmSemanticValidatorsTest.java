package kz.rm.validation;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RmSemanticValidatorsTest {
    @Test void unicodeAndIdentityRules() {
        assertThat(SafeTextValidator.normalized("  Cafe\u0301  ",200,true,"name")).isEqualTo("Café");
        assertThatThrownBy(()->SafeTextValidator.requireSafe("a\u202Eb")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->SafeTextValidator.requireSafe("a\u0000b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->SafeTextValidator.requireSafe(String.valueOf((char)0xD800))).isInstanceOf(IllegalArgumentException.class);
        assertThat(EmailValidator.normalizeIam(" User@Example.KZ ")).isEqualTo("user@example.kz");
        assertThatThrownBy(()->EmailValidator.normalizeIam("a@@example.kz")).isInstanceOf(IllegalArgumentException.class);
        assertThat(PhoneValidator.normalizeIamE164("+77011234567")).isEqualTo("+77011234567");
        assertThatThrownBy(()->PhoneValidator.normalizeIamE164("87011234567")).isInstanceOf(IllegalArgumentException.class);
    }
}
