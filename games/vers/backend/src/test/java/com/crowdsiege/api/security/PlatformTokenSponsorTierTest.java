package com.crowdsiege.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Lenient reading of the platform token's sponsorTier claim: only an integral 0..2 counts, anything else is tier 0.
 */
class PlatformTokenSponsorTierTest {

    @Test
    void integralValuesInRangeAreKept() {
        assertThat(PlatformTokenVerifier.sponsorTier(0)).isZero();
        assertThat(PlatformTokenVerifier.sponsorTier(1)).isEqualTo(1);
        assertThat(PlatformTokenVerifier.sponsorTier(2)).isEqualTo(2);
        assertThat(PlatformTokenVerifier.sponsorTier(2L)).isEqualTo(2);
    }

    @Test
    void missingOrInvalidValuesAreTierZero() {
        assertThat(PlatformTokenVerifier.sponsorTier(null)).isZero();
        assertThat(PlatformTokenVerifier.sponsorTier(3)).isZero();
        assertThat(PlatformTokenVerifier.sponsorTier(-1)).isZero();
        assertThat(PlatformTokenVerifier.sponsorTier(Long.MAX_VALUE)).isZero();
        assertThat(PlatformTokenVerifier.sponsorTier(1.5)).isZero();
        assertThat(PlatformTokenVerifier.sponsorTier(2.0)).isZero();
        assertThat(PlatformTokenVerifier.sponsorTier("2")).isZero();
        assertThat(PlatformTokenVerifier.sponsorTier(true)).isZero();
    }
}
