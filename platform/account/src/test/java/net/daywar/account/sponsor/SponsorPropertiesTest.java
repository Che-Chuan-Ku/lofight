package net.daywar.account.sponsor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Plan table checks and the tier thresholds (0, > 0, >= 200). */
class SponsorPropertiesTest {

    private static SponsorProperties valid() {
        SponsorProperties p = new SponsorProperties();
        p.setPlans(List.of(new SponsorProperties.Plan("TWD_10", 10), new SponsorProperties.Plan("TWD_200", 200)));
        return p;
    }

    @Test
    void validTableIsAccepted() {
        assertThatCode(valid()::afterPropertiesSet).doesNotThrowAnyException();
        assertThat(valid().minAmountTwd()).isEqualTo(10);
    }

    @Test
    void rejectsPlanBelowMinimum() {
        SponsorProperties p = valid();
        p.setPlans(List.of(new SponsorProperties.Plan("TWD_5", 5)));
        assertThatThrownBy(p::afterPropertiesSet).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsBadPlanId() {
        SponsorProperties p = valid();
        p.setPlans(List.of(new SponsorProperties.Plan("", 10)));
        assertThatThrownBy(p::afterPropertiesSet).isInstanceOf(IllegalStateException.class);
        p.setPlans(List.of(new SponsorProperties.Plan("X".repeat(17), 10)));
        assertThatThrownBy(p::afterPropertiesSet).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsTier2ThresholdBelowSmallestPlan() {
        SponsorProperties p = valid();
        p.setTier2MinTwd(9);
        assertThatThrownBy(p::afterPropertiesSet).isInstanceOf(IllegalStateException.class);
        p.setTier2MinTwd(10);
        assertThatCode(p::afterPropertiesSet).doesNotThrowAnyException();
    }

    @Test
    void tierBoundaries() {
        SponsorProperties p = valid();
        assertThat(p.tierOf(0)).isZero();
        assertThat(p.tierOf(10)).isEqualTo(1);
        assertThat(p.tierOf(199)).isEqualTo(1);
        assertThat(p.tierOf(200)).isEqualTo(2);
        assertThat(p.tierOf(1000)).isEqualTo(2);
        assertThat(SponsorTier.of(200, 300)).isEqualTo(SponsorTier.STATIC);
        assertThat(SponsorTier.of(0, 0)).isEqualTo(SponsorTier.NONE);
    }
}
