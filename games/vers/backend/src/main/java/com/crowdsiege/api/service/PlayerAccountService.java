package com.crowdsiege.api.service;

import com.crowdsiege.api.common.exception.BusinessException;
import com.crowdsiege.api.common.exception.CommonErrorCode;
import com.crowdsiege.api.model.PlayerKind;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maps a platform account to this game's player row (SSO phase 2). The first call with a valid platform token creates
 * the player and its empty wallet; concurrent first calls are safe (INSERT ... ON CONFLICT on the unique account_id).
 * Every call refreshes the nickname and sponsor tier snapshots when the token carries different values (sponsorship
 * itself is handled by the platform account service; this game only shows the tier on the leaderboard).
 */
@Service
public class PlayerAccountService {

    private static final Logger log = LoggerFactory.getLogger(PlayerAccountService.class);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public PlayerAccountService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Active player id of the account, created on first use; the nickname and tier snapshots follow the token. */
    @Transactional
    public Long resolve(UUID accountId, String nickname, int sponsorTier) {
        // timestamp(3) columns hold UTC (application.yml hibernate.jdbc.time_zone); bind a UTC LocalDateTime.
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        List<Long> created = jdbc.queryForList("""
                INSERT INTO players (id, account_id, player_kind, nickname, sponsor_tier, created_at, updated_at,
                                     created_by, updated_by)
                SELECT s.id, ?, ?, ?, ?, ?, ?, s.id, s.id FROM (SELECT nextval('players_id_seq') AS id) s
                ON CONFLICT (account_id) DO NOTHING
                RETURNING id
                """, Long.class, accountId, PlayerKind.MEMBER.getCode(), nickname, sponsorTier, now, now);
        Long playerId;
        if (!created.isEmpty()) {
            playerId = created.get(0);
            jdbc.update("""
                    INSERT INTO wallets (player_id, game, coins, created_at, updated_at, created_by, updated_by)
                    VALUES (?, 0, 0, ?, ?, ?, ?)
                    ON CONFLICT (player_id, game) DO NOTHING
                    """, playerId, now, now, playerId, playerId);
            log.info("player_created_for_account playerId={}", playerId);
            return playerId;
        }
        List<Long> existing = jdbc.queryForList("SELECT id FROM players WHERE account_id = ? AND is_deleted = false",
                Long.class, accountId);
        if (existing.isEmpty()) {
            // Row soft-deleted by an operator: the account may not play.
            throw new BusinessException(CommonErrorCode.TOKEN_INVALID);
        }
        playerId = existing.get(0);
        // Snapshots of the platform nickname and sponsor tier (leaderboard); written only when one changed.
        jdbc.update("""
                UPDATE players SET nickname = ?, sponsor_tier = ?, updated_at = ?, updated_by = id
                WHERE id = ? AND (nickname <> ? OR sponsor_tier <> ?)
                """, nickname, sponsorTier, now, playerId, nickname, sponsorTier);
        return playerId;
    }
}
