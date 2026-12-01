package kz.rm.validation;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RmValidationRulesTest {
    @Test void boundedValuesAndFormats() {
        RmValidationRules.requirePage(0,100);
        RmValidationRules.requireHistoryLimit(100);
        RmValidationRules.requireExpiryDays(365);
        RmValidationRules.requireContactFields("Name",null,null);
        assertThatThrownBy(()->RmValidationRules.requirePage(-1,20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->RmValidationRules.requirePage(0,101)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->RmValidationRules.requireName("x".repeat(201))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->RmValidationRules.requireContactFields("Name","x".repeat(321),null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->RmValidationRules.requireContactFields("Name",null,"x".repeat(51))).isInstanceOf(IllegalArgumentException.class);
        assertThat("ABC").matches(RmValidationRules.ROLE_CODE);
        assertThat("A").doesNotMatch(RmValidationRules.ROLE_CODE);
        assertThat("request001").matches(RmValidationRules.REQUEST_KEY);
        assertThat("bad").doesNotMatch(RmValidationRules.REQUEST_KEY);
    }
}
