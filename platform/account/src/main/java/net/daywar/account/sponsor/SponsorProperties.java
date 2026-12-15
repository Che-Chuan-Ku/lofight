package net.daywar.account.sponsor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sponsor plans, open-order limit and tier threshold (ported from DAYWAR ver.S TopupProperties; sponsoring pays no
 * coins, so there is no exchange rate). Presets only: the server decides the amount from the plan id.
 */
@ConfigurationProperties(prefix = "sponsor")
public class SponsorProperties implements InitializingBean {

    private List<Plan> plans = new ArrayList<>();
    private int maxOpenOrders = 3;
    private Duration openOrderWindow = Duration.ofMinutes(30);
    private int tier2MinTwd = 200;
    private Duration createdExpireAfter = Duration.ofHours(2);
    private Duration awaitingGrace = Duration.ofDays(1);

    public Optional<Plan> findPlan(String planId) {
        return plans.stream().filter(p -> p.getId().equals(planId)).findFirst();
    }

    public int minAmountTwd() {
        return plans.stream().mapToInt(Plan::getAmountTwd).min().orElse(0);
    }

    /** Tier of a cumulative total (0 / 1 / 2). */
    public int tierOf(int totalTwd) {
        return SponsorTier.of(totalTwd, tier2MinTwd).level();
    }

    /** Fails startup on an inconsistent plan table or threshold. */
    @Override
    public void afterPropertiesSet() {
        for (Plan p : plans) {
            if (p.getId() == null || p.getId().isBlank() || p.getId().length() > 16) {
                throw new IllegalStateException("sponsor.plans[].id must be 1..16 characters");
            }
            if (p.getAmountTwd() < 10) {
                throw new IllegalStateException("sponsor.plans[].amount-twd must be >= 10");
            }
        }
        if (!plans.isEmpty() && tier2MinTwd < minAmountTwd()) {
            throw new IllegalStateException("sponsor.tier2-min-twd must be >= the smallest plan amount");
        }
        if (maxOpenOrders < 1) {
            throw new IllegalStateException("sponsor.max-open-orders must be >= 1");
        }
    }

    public List<Plan> getPlans() {
        return plans;
    }

    public void setPlans(List<Plan> plans) {
        this.plans = plans;
    }

    public int getMaxOpenOrders() {
        return maxOpenOrders;
    }

    public void setMaxOpenOrders(int maxOpenOrders) {
        this.maxOpenOrders = maxOpenOrders;
    }

    public Duration getOpenOrderWindow() {
        return openOrderWindow;
    }

    public void setOpenOrderWindow(Duration openOrderWindow) {
        this.openOrderWindow = openOrderWindow;
    }

    public int getTier2MinTwd() {
        return tier2MinTwd;
    }

    public void setTier2MinTwd(int tier2MinTwd) {
        this.tier2MinTwd = tier2MinTwd;
    }

    public Duration getCreatedExpireAfter() {
        return createdExpireAfter;
    }

    public void setCreatedExpireAfter(Duration createdExpireAfter) {
        this.createdExpireAfter = createdExpireAfter;
    }

    public Duration getAwaitingGrace() {
        return awaitingGrace;
    }

    public void setAwaitingGrace(Duration awaitingGrace) {
        this.awaitingGrace = awaitingGrace;
    }

    public static class Plan {

        private String id;
        private int amountTwd;

        public Plan() {
        }

        public Plan(String id, int amountTwd) {
            this.id = id;
            this.amountTwd = amountTwd;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public int getAmountTwd() {
            return amountTwd;
        }

        public void setAmountTwd(int amountTwd) {
            this.amountTwd = amountTwd;
        }
    }
}
