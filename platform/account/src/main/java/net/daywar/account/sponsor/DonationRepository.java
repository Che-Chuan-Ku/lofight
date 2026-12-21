package net.daywar.account.sponsor;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** donations (streamer-link notifications, see V4 migration); plain JDBC like the rest of the service. */
@Repository
public class DonationRepository {

    public static final String MATCHED = "MATCHED";
    public static final String UNMATCHED = "UNMATCHED";
    public static final String AMBIGUOUS = "AMBIGUOUS";
    public static final String DEFAULT_NAME = "DEFAULT_NAME";
    public static final String SIMULATED = "SIMULATED";
    public static final String INVALID = "INVALID";
    public static final String ERROR = "ERROR";

    /**
     * One row to insert. accountId is set only for MATCHED (credited automatically in the same transaction). The
     * payload never contains CheckMacValue.
     */
    public record Row(String merchantTradeNo, String tradeNo, Integer amountTwd, String patronName, String patronNote,
                      String paymentType, String paymentDate, BigDecimal chargeFee, boolean simulatePaid,
                      String matchStatus, UUID accountId, String errorClass, String payload) {
    }

    private final JdbcTemplate jdbc;

    public DonationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean existsByTradeNo(String tradeNo) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM donations WHERE trade_no = ?", Integer.class, tradeNo);
        return n != null && n > 0;
    }

    /**
     * Plain INSERT: a duplicate trade_no raises DuplicateKeyException (a DataIntegrityViolationException), which rolls
     * the caller's transaction back before any money moves.
     */
    public void insert(Row r, Instant now) {
        boolean credited = r.accountId() != null;
        jdbc.update("INSERT INTO donations (merchant_trade_no, trade_no, amount_twd, patron_name, patron_note, payment_type, "
                        + "payment_date, charge_fee, simulate_paid, match_status, account_id, credited_at, credit_source, "
                        + "error_class, payload, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                r.merchantTradeNo(), r.tradeNo(), r.amountTwd(), truncate(r.patronName(), 100),
                truncate(r.patronNote(), 200), truncate(r.paymentType(), 50), truncate(r.paymentDate(), 32), r.chargeFee(),
                r.simulatePaid(), r.matchStatus(), r.accountId(), credited ? Timestamp.from(now) : null,
                credited ? "AUTO" : null, truncate(r.errorClass(), 64), r.payload(), Timestamp.from(now),
                Timestamp.from(now));
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        // Never split a surrogate pair (the patron name and note are free text).
        int end = Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max;
        return value.substring(0, end);
    }
}
