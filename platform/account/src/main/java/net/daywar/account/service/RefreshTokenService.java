package net.daywar.account.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import net.daywar.account.config.AccountProperties;
import net.daywar.account.repo.RefreshTokenRepository;
import net.daywar.account.repo.RefreshTokenRepository.StoredToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Refresh tokens: 256-bit random values handed out once (cookie) and stored only as SHA-256. Each use rotates the
 * token within its family; a token that was already rotated and comes back is treated as stolen and every token of
 * the account is revoked (the result is committed before the caller answers 401), unless it comes back within the grace window.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenRepository tokens;
    /** Hard cap on grace siblings per rotated token, so one old token cannot fan out into many live ones. */
    static final int MAX_GRACE_TOKENS = 10;

    private final Duration ttl;
    private final Duration grace;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository tokens, AccountProperties properties, Clock clock) {
        this.tokens = tokens;
        this.ttl = properties.refreshTokenTtl();
        this.grace = properties.refreshTokenGrace() == null ? Duration.ZERO : properties.refreshTokenGrace();
        this.clock = clock;
    }

    public record Rotation(UUID accountId, String token) {
    }

    /** Starts a new family (one per sign-in) and returns the raw token for the cookie. */
    public String issue(UUID accountId) {
        return insert(accountId, UUID.randomUUID(), clock.instant()).raw();
    }

    public Duration ttl() {
        return ttl;
    }

    /** Rotates a presented token. Empty = not usable (unknown, expired, revoked or replayed). */
    @Transactional
    public Optional<Rotation> rotate(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 200) {
            return Optional.empty();
        }
        Optional<StoredToken> found = tokens.lockByHash(hash(raw));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        StoredToken t = found.get();
        Instant now = clock.instant();
        // Revoked (logout, Google takeover, earlier replay) or expired: never covered by the grace window.
        if (t.revokedAt() != null || !t.expiresAt().isAfter(now)) {
            return Optional.empty();
        }
        if (t.usedAt() != null) {
            if (now.isBefore(t.usedAt().plus(grace))) {
                // Parallel tab or lost response: hand out a sibling in the same family. The successor issued to the
                // first caller stays valid. Capped per rotated token; beyond the cap we refuse without revoking.
                if (tokens.countGraceTokens(t.id()) >= MAX_GRACE_TOKENS) {
                    log.warn("refresh_token_grace_cap account={} family={}", t.accountId(), t.familyId());
                    return Optional.empty();
                }
                Issued sibling = insert(t.accountId(), t.familyId(), now, t.id());
                return Optional.of(new Rotation(t.accountId(), sibling.raw()));
            }
            int revoked = tokens.revokeAccount(t.accountId(), now);
            log.warn("refresh_token_replay account={} family={} revoked={}", t.accountId(), t.familyId(), revoked);
            return Optional.empty();
        }
        Issued next = insert(t.accountId(), t.familyId(), now);
        tokens.markUsed(t.id(), next.id(), now);
        return Optional.of(new Rotation(t.accountId(), next.raw()));
    }

    /** Logout: revokes the presented token's family. Unknown tokens are ignored. */
    @Transactional
    public void revokeFamilyOf(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 200) {
            return;
        }
        tokens.lockByHash(hash(raw)).ifPresent(t -> tokens.revokeFamily(t.familyId(), clock.instant()));
    }

    @Transactional
    public void revokeAll(UUID accountId) {
        tokens.revokeAccount(accountId, clock.instant());
    }

    /** Daily: rows past expiry (plus a day) are no longer needed, not even for replay detection. */
    @Scheduled(fixedDelay = 86_400_000, initialDelay = 600_000)
    public void purgeExpired() {
        int n = tokens.deleteExpiredBefore(clock.instant().minus(Duration.ofDays(1)));
        if (n > 0) {
            log.info("refresh_tokens_purged count={}", n);
        }
    }

    private record Issued(UUID id, String raw) {
    }

    private Issued insert(UUID accountId, UUID familyId, Instant now) {
        return insert(accountId, familyId, now, null);
    }

    private Issued insert(UUID accountId, UUID familyId, Instant now, UUID graceOf) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        UUID id = UUID.randomUUID();
        tokens.insert(id, accountId, familyId, hash(raw), now, now.plus(ttl), graceOf);
        return new Issued(id, raw);
    }

    static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
