package net.daywar.account.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** One definition of the default nickname for the generator and the donation matcher; one comparison rule. */
class NicknameRulesTest {

    @Test
    void everyGeneratedDefaultNameIsRecognised() {
        for (int i = 0; i < 2000; i++) {
            String name = AccountService.defaultNickname();
            assertThat(name).matches("^勇者[0-9]{3}$");
            assertThat(NicknameRules.isSystemDefaultName(NicknameRules.normalize(name))).as(name).isTrue();
        }
    }

    @Test
    void onlyTheExactDefaultShapeCounts() {
        assertThat(NicknameRules.isSystemDefaultName("勇者000")).isTrue();
        assertThat(NicknameRules.isSystemDefaultName("勇者999")).isTrue();
        // Full-width digits fold to ASCII under NFKC, so they count once normalized.
        assertThat(NicknameRules.isSystemDefaultName(NicknameRules.normalize(" 勇者１２３ "))).isTrue();
        for (String other : new String[] { "勇者12", "勇者1234", "勇者abc", "勇者", "小勇者123", "勇者12a", "", null }) {
            assertThat(NicknameRules.isSystemDefaultName(other)).as(String.valueOf(other)).isFalse();
        }
    }

    @Test
    void normalizeFoldsWidthCaseAndOuterSpace() {
        assertThat(NicknameRules.normalize("  ＢＯＢ ")).isEqualTo("bob");
        assertThat(NicknameRules.normalize("Bob")).isEqualTo(NicknameRules.normalize("ｂｏｂ"));
        assertThat(NicknameRules.normalize("小明")).isEqualTo("小明");
    }
}
