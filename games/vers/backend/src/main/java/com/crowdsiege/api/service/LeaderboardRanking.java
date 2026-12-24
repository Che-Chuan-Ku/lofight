package com.crowdsiege.api.service;

import com.crowdsiege.api.model.Game;
import com.crowdsiege.api.model.LeaderboardEntry;
import java.util.Comparator;

/**
 * Ranking rule (GAP-12): victories first, faster victories first, longer-surviving defeats first,
 * then earlier settlement first. ver.C defeats rank by levels cleared, then by the earlier last clear, so waiting
 * before a jam gains nothing.
 */
public final class LeaderboardRanking {

    private static final long DEFEAT_BASE = Integer.MAX_VALUE;
    private static final long MAX_LEVELS = 100;
    /** Larger than any run length in seconds (runs are abandoned after 24 h). */
    private static final long LEVEL_WEIGHT = 1_000_000;

    public static final Comparator<LeaderboardEntry> BOARD_ORDER = Comparator
            .comparingLong((LeaderboardEntry entry) -> scoreKey(entry))
            .thenComparing(LeaderboardEntry::getSettledAt)
            .thenComparing(LeaderboardEntry::getId);

    private LeaderboardRanking() {
    }

    /**
     * True only when the candidate is strictly better on result and seconds; ties keep the existing best.
     */
    public static boolean isStrictlyBetter(LeaderboardEntry candidate, LeaderboardEntry current) {
        return scoreKey(candidate) < scoreKey(current);
    }

    private static long scoreKey(LeaderboardEntry entry) {
        if (entry.getGame() == Game.VERC && !entry.isVictory()) {
            return DEFEAT_BASE + (MAX_LEVELS - entry.getBossesKilled()) * LEVEL_WEIGHT + entry.getLastKillSecond();
        }
        return scoreKey(entry.isVictory(), entry.getGameSeconds());
    }

    /**
     * Lower is better: victories rank by seconds ascending, defeats after all victories by seconds descending.
     */
    private static long scoreKey(boolean victory, int gameSeconds) {
        return victory ? gameSeconds : (long) Integer.MAX_VALUE + (Integer.MAX_VALUE - (long) gameSeconds);
    }
}
