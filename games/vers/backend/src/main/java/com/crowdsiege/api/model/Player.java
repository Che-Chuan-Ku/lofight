package com.crowdsiege.api.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.SQLRestriction;

/**
 * Player of this game, one per platform account (account_id, SSO phase 2). Rows are created on the first call with a
 * valid platform token (PlayerAccountService); the internal bigint id stays the key of every other table. The nickname
 * is a snapshot of the platform nickname, refreshed from the token. Legacy guest columns (device_id, is_voided,
 * merged_into_player_id) are kept in the schema but no longer written.
 */
@Entity
@Table(name = "players")
@SQLRestriction("is_deleted = false")
public class Player extends AuditedEntity {

    @Id
    private Long id;

    @Column(name = "account_id", updatable = false)
    private UUID accountId;

    @Column(name = "player_kind", nullable = false)
    private PlayerKind playerKind;

    @Column(name = "nickname", nullable = false, length = 12)
    private String nickname;

    @Column(name = "device_id", length = 64)
    private String deviceId;

    @Column(name = "is_silver_unlocked", nullable = false)
    private boolean silverUnlocked;

    @Column(name = "silver_unlocked_at")
    private Instant silverUnlockedAt;

    @Column(name = "is_voided", nullable = false)
    private boolean voided;

    @Column(name = "voided_at")
    private Instant voidedAt;

    @Column(name = "merged_into_player_id")
    private Long mergedIntoPlayerId;

    /**
     * Snapshot of the platform token's sponsorTier claim (0 none, 1, 2), shown as the leaderboard frame. Read-only for the
     * ORM (insertable / updatable = false): a saved Player entity must never write a stale tier back. The only writer
     * is PlayerAccountService (plain SQL INSERT / UPDATE on every authenticated call).
     */
    @Column(name = "sponsor_tier", nullable = false, insertable = false, updatable = false)
    private short sponsorTier;

    protected Player() {
    }

    public Player(Long id, PlayerKind playerKind, String nickname, String deviceId, Instant now) {
        this.id = id;
        this.playerKind = playerKind;
        this.nickname = nickname;
        this.deviceId = deviceId;
        markCreated(now, id);
    }

    /** Member bound to a platform account (tests and fixtures; production rows come from PlayerAccountService). */
    public Player(Long id, UUID accountId, String nickname, Instant now) {
        this(id, PlayerKind.MEMBER, nickname, null, now);
        this.accountId = accountId;
    }

    public boolean isGuest() {
        return playerKind == PlayerKind.GUEST;
    }

    public void unlockSilver(Instant now) {
        this.silverUnlocked = true;
        this.silverUnlockedAt = now;
        markUpdated(now, id);
    }

    public Long getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public PlayerKind getPlayerKind() {
        return playerKind;
    }

    public String getNickname() {
        return nickname;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public boolean isSilverUnlocked() {
        return silverUnlocked;
    }

    public Instant getSilverUnlockedAt() {
        return silverUnlockedAt;
    }

    public boolean isVoided() {
        return voided;
    }

    public Instant getVoidedAt() {
        return voidedAt;
    }

    public Long getMergedIntoPlayerId() {
        return mergedIntoPlayerId;
    }

    public int getSponsorTier() {
        return sponsorTier;
    }
}
