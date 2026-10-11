package cn.campus.auth;

import cn.campus.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class PasswordPolicyTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings={"admin","123456","Abc123!xy","alllowercase1!","ALLUPPERCASE1!","NoNumbersHere!","NoSymbols1234",
        "Abc123456! "," Abc123456!","Abc123 456!","Abc123\t456!","Abc123\n456!","Abc123\u00a0456!","Abc123\u200b456!",
        "Abc123456！","密Abc123456!","Password123!","Admin123456!","Qwerty123456!","Welcome123!"})
    void rejectsWeakOrForbiddenPasswords(String password) {
        assertThatThrownBy(()->PasswordPolicy.check(password)).isInstanceOf(BusinessException.class);
    }
    @Test void acceptsAllFourClassesAndExactLengthBoundaries() {
        assertThatCode(()->PasswordPolicy.check("Az9!xyzuvw")).doesNotThrowAnyException();
        assertThatCode(()->PasswordPolicy.check("Az9!"+"x".repeat(68))).doesNotThrowAnyException();
        assertThatThrownBy(()->PasswordPolicy.check("Az9!"+"x".repeat(69))).isInstanceOf(BusinessException.class);
    }
    @Test void blocksAccountNameEvenWithPunctuationAndMixedCase() {
        assertThatThrownBy(()->PasswordPolicy.check("Feng-Kai-Mao123!","Fengkaimao")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->PasswordPolicy.check("123JIAOshi!x","Jiaoshi")).isInstanceOf(BusinessException.class);
        assertThatCode(()->PasswordPolicy.check("CampusTest2026!","Fengkaimao")).doesNotThrowAnyException();
    }
}
