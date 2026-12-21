package net.daywar.account.service;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Locale;

/**
 * The single nickname comparison rule (ported from DAYWAR ver.S NicknameRules): NFKC, strip, then lower-case, so
 * full-width "Ｂｏｂ" equals "bob". Used by the banned-word check and by the donation matcher. Also owns the system
 * default nickname ("勇者" + exactly three ASCII digits): the generator and the detector share one definition.
 */
public final class NicknameRules {

    static final String DEFAULT_PREFIX = "勇者";
    static final int DEFAULT_DIGITS = 3;
    private static final SecureRandom RANDOM = new SecureRandom();

    private NicknameRules() {
    }

    public static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    /** A fresh system default nickname, given at registration. */
    public static String newDefaultName() {
        return DEFAULT_PREFIX + String.format(Locale.ROOT, "%0" + DEFAULT_DIGITS + "d",
                RANDOM.nextInt((int) Math.pow(10, DEFAULT_DIGITS)));
    }

    /**
     * True when the (already normalized) name has the shape of the system default nickname: "勇者" + exactly three ASCII
     * digits (000-999). A default name is shared by many accounts and identifies nobody.
     */
    public static boolean isSystemDefaultName(String name) {
        if (name == null || !name.startsWith(DEFAULT_PREFIX)
                || name.length() != DEFAULT_PREFIX.length() + DEFAULT_DIGITS) {
            return false;
        }
        return name.substring(DEFAULT_PREFIX.length()).chars().allMatch(c -> c >= '0' && c <= '9');
    }
}
