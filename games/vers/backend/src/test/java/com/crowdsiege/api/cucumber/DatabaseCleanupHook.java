package com.crowdsiege.api.cucumber;

import com.crowdsiege.api.config.AdRewardProperties;
import com.crowdsiege.api.config.GameProperties;
import com.crowdsiege.api.steps.economy.aggregate_given.SeasonSettlementGivenSteps;
import io.cucumber.java.Before;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Resets database, stubs and mutable settings before every scenario.
 */
public class DatabaseCleanupHook {

    private static final String TRUNCATE_ALL = "TRUNCATE TABLE season_settlements, player_events, "
            + "leaderboard_entries, run_boss_kills, "
            + "coin_ledger_entries, buff_inventories, runs, wallets, refresh_tokens, player_identities, players "
            + "RESTART IDENTITY CASCADE";

    private static String defaultBuildVersion;
    private static String defaultBoardVersion;
    private static String defaultPublisherId;
    private static boolean adRewardDefaultsCaptured;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MutableClock clock;

    @Autowired
    private GameProperties gameProperties;

    @Autowired
    private AdRewardProperties adRewardProperties;

    @Before(order = 0)
    public void resetState() {
        jdbcTemplate.execute(SeasonSettlementGivenSteps.FAILURE_TRIGGER_CLEANUP);
        jdbcTemplate.execute(TRUNCATE_ALL);
        clock.reset();
        resetGameProperties();
        resetAdRewardProperties();
    }

    private void resetAdRewardProperties() {
        if (!adRewardDefaultsCaptured) {
            defaultPublisherId = adRewardProperties.getPublisherId();
            adRewardDefaultsCaptured = true;
        }
        adRewardProperties.setPublisherId(defaultPublisherId);
    }

    private void resetGameProperties() {
        if (defaultBoardVersion == null) {
            defaultBuildVersion = gameProperties.getBuildVersion();
            defaultBoardVersion = gameProperties.getBoardVersion();
        }
        gameProperties.setBuildVersion(defaultBuildVersion);
        gameProperties.setBoardVersion(defaultBoardVersion);
    }
}
