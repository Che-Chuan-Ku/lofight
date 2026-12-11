package com.crowdsiege.api.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NicknameRulesTest {

    @Test
    void normalizeFoldsFullWidthCaseAndOuterWhitespace() {
        assertThat(NicknameRules.normalize("Ｂｏｂ")).isEqualTo(NicknameRules.normalize("Bob")).isEqualTo("bob");
        assertThat(NicknameRules.normalize("　 Bob 　")).isEqualTo("bob");
        assertThat(NicknameRules.normalize("ＡＢＣ１２３")).isEqualTo("abc123");
    }

    @Test
    void rejectsControlFormatAndSpecialSpaceCharacters() {
        for (String bad : new String[]{"a​b", "a‌b", "a‍b", "﻿ab", "a b", "a　b",
                "a b", "a b", "a\u0007b", "a\tb", "ab"}) {
            assertThat(NicknameRules.hasIllegalCharacter(bad)).as("U+%04X", (int) bad.chars()
                    .filter(c -> c > 127 || c < 32).findFirst().orElse(0)).isTrue();
        }
        assertThat(NicknameRules.hasIllegalCharacter("勇者 a b 😀 Ａ")).isFalse();
    }

    @Test
    void systemDefaultNameIsThePlatformShape() {
        // Platform default nickname: "勇者" + String.format("%03d", 0..999) (platform/account AccountService).
        for (int n = 0; n < 1000; n++) {
            assertThat(NicknameRules.isSystemDefaultName("勇者" + String.format("%03d", n))).isTrue();
        }
        assertThat(NicknameRules.isSystemDefaultName("勇者99")).isFalse();
        assertThat(NicknameRules.isSystemDefaultName("勇者1000")).isFalse();
        assertThat(NicknameRules.isSystemDefaultName("勇者abc")).isFalse();
        assertThat(NicknameRules.isSystemDefaultName("老兵512")).isFalse();
        assertThat(NicknameRules.isSystemDefaultName(null)).isFalse();
        assertThat(NicknameRules.isSystemDefaultName(NicknameRules.normalize("勇者５００"))).isTrue();
    }
}
