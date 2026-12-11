package net.daywar.account.repo;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class RefreshTokenRepository {

    public record StoredToken(UUID id, UUID accountId, UUID familyId, Instant expiresAt, Instant usedAt,
                              Instant revokedAt) {
    }

    private static final RowMapper<StoredToken> MAPPER = (ResultSet rs, int i) -> new StoredToken(
            rs.getObject("id", UUID.class),
            rs.getObject("account_id", UUID.class),
            rs.getObject("family_id", UUID.class),
            toInstant(rs.getTimestamp("expires_at")),
            toInstant(rs.getTimestamp("used_at")),
            toInstant(rs.getTimestamp("revoked_at")));

    private final JdbcTemplate jdbc;

    public RefreshTokenRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, UUID accountId, UUID familyId, String tokenHash, Instant now, Instant expiresAt) {
        insert(id, accountId, familyId, tokenHash, now, expiresAt, null);
    }

    /** graceOf: the already rotated token this one was handed out for (grace window), null for normal tokens. */
    public void insert(UUID id, UUID accountId, UUID familyId, String tokenHash, Instant now, Instant expiresAt,
                       UUID graceOf) {
        jdbc.update("INSERT INTO refresh_tokens (id, account_id, family_id, token_hash, created_at, expires_at, "
                + "grace_of) VALUES (?, ?, ?, ?, ?, ?, ?)", id, accountId, familyId, tokenHash, ts(now),
                ts(expiresAt), graceOf);
    }

    public int countGraceTokens(UUID rotatedTokenId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE grace_of = ?", Integer.class,
                rotatedTokenId);
        return n == null ? 0 : n;
    }

    /** Row lock: two refreshes with the same token are serialised, so only one of them can rotate it. */
    public Optional<StoredToken> lockByHash(String tokenHash) {
        return jdbc.query("SELECT id, account_id, family_id, expires_at, used_at, revoked_at FROM refresh_tokens "
                + "WHERE token_hash = ? FOR UPDATE", MAPPER, tokenHash).stream().findFirst();
    }

    public void markUsed(UUID id, UUID replacedBy, Instant now) {
        jdbc.update("UPDATE refresh_tokens SET used_at = ?, replaced_by = ? WHERE id = ?", ts(now), replacedBy, id);
    }

    public int revokeFamily(UUID familyId, Instant now) {
        return jdbc.update("UPDATE refresh_tokens SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL",
                ts(now), familyId);
    }

    public int revokeAccount(UUID accountId, Instant now) {
        return jdbc.update("UPDATE refresh_tokens SET revoked_at = ? WHERE account_id = ? AND revoked_at IS NULL",
                ts(now), accountId);
    }

    public int deleteExpiredBefore(Instant cutoff) {
        return jdbc.update("DELETE FROM refresh_tokens WHERE expires_at < ?", ts(cutoff));
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }

    private static Instant toInstant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
