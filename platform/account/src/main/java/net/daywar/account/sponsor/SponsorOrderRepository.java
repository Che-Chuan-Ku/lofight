package net.daywar.account.sponsor;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** sponsor_orders and the sponsor columns of accounts (plain JDBC, like the rest of the service). */
@Repository
public class SponsorOrderRepository {

    private static final String COLUMNS = "id, account_id, merchant_trade_no, plan_id, amount_twd, ecpay_env, merchant_id, "
            + "created_at, payment_status, trade_no, payment_type, rtn_code, rtn_msg, trade_amt, charge_fee, is_simulated, "
            + "failure_reason, atm_bank_code, atm_v_account, payment_expire_at, paid_at, last_queried_at, "
            + "last_notify_payload, notify_count, updated_at";

    private static final RowMapper<SponsorOrder> MAPPER = (ResultSet rs, int i) -> new SponsorOrder(
            rs.getLong("id"),
            rs.getObject("account_id", UUID.class),
            rs.getString("merchant_trade_no"),
            rs.getString("plan_id"),
            rs.getInt("amount_twd"),
            rs.getString("ecpay_env"),
            rs.getString("merchant_id"),
            instant(rs, "created_at"),
            SponsorOrder.Status.valueOf(rs.getString("payment_status")),
            rs.getString("trade_no"),
            rs.getString("payment_type"),
            (Integer) rs.getObject("rtn_code"),
            rs.getString("rtn_msg"),
            (Integer) rs.getObject("trade_amt"),
            rs.getBigDecimal("charge_fee"),
            rs.getBoolean("is_simulated"),
            rs.getString("failure_reason"),
            rs.getString("atm_bank_code"),
            rs.getString("atm_v_account"),
            instant(rs, "payment_expire_at"),
            instant(rs, "paid_at"),
            instant(rs, "last_queried_at"),
            rs.getString("last_notify_payload"),
            rs.getInt("notify_count"),
            instant(rs, "updated_at"));

    private final JdbcTemplate jdbc;

    public SponsorOrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts a CREATED order; false when the trade number is already taken (caller retries with a new one). */
    public boolean insert(UUID accountId, String merchantTradeNo, String planId, int amountTwd, String ecpayEnv,
                          String merchantId, Instant now) {
        // ON CONFLICT instead of catching the unique violation: a failed statement would abort the whole PostgreSQL
        // transaction, including the account row lock held by the caller.
        return jdbc.update("INSERT INTO sponsor_orders (account_id, merchant_trade_no, plan_id, amount_twd, payment_status, "
                        + "ecpay_env, merchant_id, created_at, updated_at) VALUES (?, ?, ?, ?, 'CREATED', ?, ?, ?, ?) "
                        + "ON CONFLICT (merchant_trade_no) DO NOTHING",
                accountId, merchantTradeNo, planId, amountTwd, ecpayEnv, merchantId, ts(now), ts(now)) == 1;
    }

    public Optional<SponsorOrder> findByMerchantTradeNo(String merchantTradeNo) {
        return first(jdbc.query("SELECT " + COLUMNS + " FROM sponsor_orders WHERE merchant_trade_no = ?", MAPPER,
                merchantTradeNo));
    }

    /** Row lock that serializes every notification / query for one order; always taken before the account row lock. */
    public Optional<SponsorOrder> lockByMerchantTradeNo(String merchantTradeNo) {
        return first(jdbc.query("SELECT " + COLUMNS + " FROM sponsor_orders WHERE merchant_trade_no = ? FOR UPDATE",
                MAPPER, merchantTradeNo));
    }

    public long countOpenSince(UUID accountId, Instant from) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM sponsor_orders WHERE account_id = ? "
                + "AND payment_status IN ('CREATED', 'AWAITING_PAYMENT') AND created_at >= ?", Long.class, accountId, ts(from));
        return n == null ? 0 : n;
    }

    /** Writes every mutable column of the order (the caller holds its row lock). */
    public void save(SponsorOrder o) {
        jdbc.update("UPDATE sponsor_orders SET payment_status = ?, trade_no = ?, payment_type = ?, rtn_code = ?, rtn_msg = ?, "
                        + "trade_amt = ?, charge_fee = ?, is_simulated = ?, failure_reason = ?, atm_bank_code = ?, "
                        + "atm_v_account = ?, payment_expire_at = ?, paid_at = ?, last_queried_at = ?, last_notify_payload = ?, "
                        + "notify_count = ?, updated_at = ? WHERE id = ?",
                o.getPaymentStatus().name(), o.getTradeNo(), o.getPaymentType(), o.getRtnCode(), o.getRtnMsg(),
                o.getTradeAmt(), o.getChargeFee(), o.isSimulated(), o.getFailureReason(), o.getAtmBankCode(),
                o.getAtmVAccount(), ts(o.getPaymentExpireAt()), ts(o.getPaidAt()), ts(o.getLastQueriedAt()),
                o.getLastNotifyPayload(), o.getNotifyCount(), ts(o.getUpdatedAt()), o.getId());
    }

    /** Atomic cumulative add; the only write path of sponsored_total_twd / first_sponsored_at. Returns the new total. */
    public int addSponsorship(UUID accountId, int amountTwd, Instant now) {
        Integer total = jdbc.queryForObject("UPDATE accounts SET sponsored_total_twd = sponsored_total_twd + ?, "
                + "first_sponsored_at = COALESCE(first_sponsored_at, ?) WHERE id = ? RETURNING sponsored_total_twd",
                Integer.class, amountTwd, ts(now), accountId);
        if (total == null) {
            throw new IllegalStateException("account not found");
        }
        return total;
    }

    public int sponsoredTotal(UUID accountId) {
        List<Integer> total = jdbc.queryForList("SELECT sponsored_total_twd FROM accounts WHERE id = ?", Integer.class,
                accountId);
        return total.isEmpty() || total.get(0) == null ? 0 : total.get(0);
    }

    /** Serializes one account's order creation so the open-order limit cannot be raced. */
    public boolean lockAccount(UUID accountId) {
        return !jdbc.queryForList("SELECT id FROM accounts WHERE id = ? FOR UPDATE", UUID.class, accountId).isEmpty();
    }

    private static <T> Optional<T> first(List<T> rows) {
        return rows.stream().findFirst();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
