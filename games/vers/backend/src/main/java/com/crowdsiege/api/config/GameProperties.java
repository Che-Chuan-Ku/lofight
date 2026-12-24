package com.crowdsiege.api.config;

import com.crowdsiege.api.model.BuffItem;
import com.crowdsiege.api.model.Game;
import com.crowdsiege.api.model.Season;
import com.crowdsiege.api.model.Tier;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Backend game settings (erm.dbml "config-only values"): build version, TTLs, prices, coin tables, thresholds.
 * The current board version (season) is derived from the build version's "major.minor" (AMB-S6=b).
 */
@ConfigurationProperties(prefix = "game")
public class GameProperties implements InitializingBean {

    /**
     * Build version (pom.xml project.version, injected by Maven resource filtering), e.g. 19.1.0-SNAPSHOT.
     */
    private String buildVersion;
    private String boardVersion;
    private Duration abandonTimeout;
    private int ledgerPageSize;
    private int leaderboardSize;
    private int leaderboardNeighborSpan;
    private int silverUnlockBossSeq;
    private ZoneId responseZone;
    private Map<BuffItem, Integer> shopPrices = new EnumMap<>(BuffItem.class);
    private Map<Tier, TierRule> tiers = new EnumMap<>(Tier.class);
    private VercRule verc = new VercRule();

    /** Rules of a run; ver.C has a single set (its runs are always BRONZE). */
    public TierRule ruleOf(Game game, Tier tier) {
        return game == Game.VERC ? verc : tierRule(tier);
    }

    /** Season key of a game: ver.S follows the build version, ver.C its own setting. */
    public String boardVersionOf(Game game) {
        return game == Game.VERC ? verc.getBoardVersion() : boardVersion;
    }

    public TierRule tierRule(Tier tier) {
        return tiers.get(tier);
    }

    public int priceOf(BuffItem buffItem) {
        return shopPrices.get(buffItem);
    }

    /**
     * Fails startup when the build version has no numeric "major.minor" prefix (no fallback season).
     */
    @Override
    public void afterPropertiesSet() {
        this.boardVersion = Season.of(buildVersion).key();
    }

    public String getBuildVersion() {
        return buildVersion;
    }

    public void setBuildVersion(String buildVersion) {
        this.buildVersion = buildVersion;
    }

    /**
     * Current season key written to new runs and used as the default leaderboard version.
     */
    public String getBoardVersion() {
        return boardVersion;
    }

    public Season currentSeason() {
        return Season.of(boardVersion);
    }

    /**
     * Overrides the derived season at runtime (test stub for "後端設定的目前版本前兩碼為").
     */
    public void setBoardVersion(String boardVersion) {
        this.boardVersion = boardVersion;
    }

    public Duration getAbandonTimeout() {
        return abandonTimeout;
    }

    public void setAbandonTimeout(Duration abandonTimeout) {
        this.abandonTimeout = abandonTimeout;
    }

    public int getLedgerPageSize() {
        return ledgerPageSize;
    }

    public void setLedgerPageSize(int ledgerPageSize) {
        this.ledgerPageSize = ledgerPageSize;
    }

    public int getLeaderboardSize() {
        return leaderboardSize;
    }

    public void setLeaderboardSize(int leaderboardSize) {
        this.leaderboardSize = leaderboardSize;
    }

    public int getLeaderboardNeighborSpan() {
        return leaderboardNeighborSpan;
    }

    public void setLeaderboardNeighborSpan(int leaderboardNeighborSpan) {
        this.leaderboardNeighborSpan = leaderboardNeighborSpan;
    }

    public int getSilverUnlockBossSeq() {
        return silverUnlockBossSeq;
    }

    public void setSilverUnlockBossSeq(int silverUnlockBossSeq) {
        this.silverUnlockBossSeq = silverUnlockBossSeq;
    }

    public ZoneId getResponseZone() {
        return responseZone;
    }

    public void setResponseZone(ZoneId responseZone) {
        this.responseZone = responseZone;
    }

    public Map<BuffItem, Integer> getShopPrices() {
        return shopPrices;
    }

    public void setShopPrices(Map<BuffItem, Integer> shopPrices) {
        this.shopPrices = shopPrices;
    }

    public Map<Tier, TierRule> getTiers() {
        return tiers;
    }

    public void setTiers(Map<Tier, TierRule> tiers) {
        this.tiers = tiers;
    }

    public VercRule getVerc() {
        return verc;
    }

    public void setVerc(VercRule verc) {
        this.verc = verc;
    }

    /**
     * ver.C settings: a "boss" is a level; its season does not follow the ver.S build version.
     */
    public static class VercRule extends TierRule {

        private String boardVersion;

        public String getBoardVersion() {
            return boardVersion;
        }

        public void setBoardVersion(String boardVersion) {
            this.boardVersion = boardVersion;
        }
    }

    /**
     * Per-tier settlement rules: boss spawn seconds and coin table indexed by boss sequence - 1.
     */
    public static class TierRule {

        private List<Integer> bossSpawnSeconds = new ArrayList<>();
        private List<Integer> bossCoins = new ArrayList<>();
        private int victoryThresholdSeconds;

        public int bossCount() {
            return bossCoins.size();
        }

        public int spawnSecondOf(int bossSeq) {
            return bossSpawnSeconds.get(bossSeq - 1);
        }

        public int coinsOf(int bossSeq) {
            return bossCoins.get(bossSeq - 1);
        }

        public List<Integer> getBossSpawnSeconds() {
            return bossSpawnSeconds;
        }

        public void setBossSpawnSeconds(List<Integer> bossSpawnSeconds) {
            this.bossSpawnSeconds = bossSpawnSeconds;
        }

        public List<Integer> getBossCoins() {
            return bossCoins;
        }

        public void setBossCoins(List<Integer> bossCoins) {
            this.bossCoins = bossCoins;
        }

        public int getVictoryThresholdSeconds() {
            return victoryThresholdSeconds;
        }

        public void setVictoryThresholdSeconds(int victoryThresholdSeconds) {
            this.victoryThresholdSeconds = victoryThresholdSeconds;
        }
    }
}
