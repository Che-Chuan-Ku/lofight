package net.daywar.account.repo;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    public record Account(UUID id, String email, String passwordHash, String googleSub, boolean emailVerified,
                          String nickname, String status, int sponsoredTotalTwd) {

        public boolean active() {
            return "active".equals(status);
        }
    }

    private static final String COLUMNS = "id, email, password_hash, google_sub, email_verified, nickname, status, sponsored_total_twd";

    private static final RowMapper<Account> MAPPER = (ResultSet rs, int i) -> new Account(
            rs.getObject("id", UUID.class),
            rs.getString("email"),
            rs.getString("password_hash"),
            rs.getString("google_sub"),
            rs.getBoolean("email_verified"),
            rs.getString("nickname"),
            rs.getString("status"),
            rs.getInt("sponsored_total_twd"));

    private final JdbcTemplate jdbc;

    public AccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Account> findById(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM accounts WHERE id = ?", MAPPER, id).stream().findFirst();
    }

    public Optional<Account> findByEmail(String email) {
        return jdbc.query("SELECT " + COLUMNS + " FROM accounts WHERE email = ?", MAPPER, email).stream().findFirst();
    }

    public Optional<Account> findByGoogleSub(String sub) {
        return jdbc.query("SELECT " + COLUMNS + " FROM accounts WHERE google_sub = ?", MAPPER, sub).stream().findFirst();
    }

    /** Row lock for the Google takeover, so two concurrent sign-ins cannot both take the same account over. */
    public Optional<Account> lockById(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM accounts WHERE id = ? FOR UPDATE", MAPPER, id).stream().findFirst();
    }

    public void insertPasswordAccount(UUID id, String email, String passwordHash, String nickname, Instant now) {
        jdbc.update("INSERT INTO accounts (id, email, password_hash, email_verified, nickname, status, created_at, "
                        + "last_login_at, password_changed_at) VALUES (?, ?, ?, false, ?, 'active', ?, ?, ?)",
                id, email, passwordHash, nickname, ts(now), ts(now), ts(now));
    }

    public void insertGoogleAccount(UUID id, String email, String googleSub, String nickname, Instant now) {
        jdbc.update("INSERT INTO accounts (id, email, google_sub, email_verified, nickname, status, created_at, "
                        + "last_login_at) VALUES (?, ?, ?, true, ?, 'active', ?, ?)",
                id, email, googleSub, nickname, ts(now), ts(now));
    }

    /** Google sign-in takes over an unverified password account: bind the subject, drop the password. */
    public void takeOverWithGoogle(UUID id, String googleSub, Instant now) {
        jdbc.update("UPDATE accounts SET google_sub = ?, password_hash = NULL, email_verified = true, "
                + "password_changed_at = ?, last_login_at = ? WHERE id = ?", googleSub, ts(now), ts(now), id);
    }

    public void touchLogin(UUID id, Instant now) {
        jdbc.update("UPDATE accounts SET last_login_at = ? WHERE id = ?", ts(now), id);
    }

    /** Id and nickname of one active account (donation matching). */
    public record NicknameRow(UUID id, String nickname) {
    }

    /**
     * Every active account's nickname. The donation matcher compares them in Java with NicknameRules.normalize (NFKC),
     * which PostgreSQL's lower() does not reproduce exactly.
     */
    public List<NicknameRow> findActiveNicknames() {
        return jdbc.query("SELECT id, nickname FROM accounts WHERE status = 'active'",
                (rs, i) -> new NicknameRow(rs.getObject("id", UUID.class), rs.getString("nickname")));
    }

    public void updateNickname(UUID id, String nickname) {
        jdbc.update("UPDATE accounts SET nickname = ? WHERE id = ?", nickname, id);
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }
}
