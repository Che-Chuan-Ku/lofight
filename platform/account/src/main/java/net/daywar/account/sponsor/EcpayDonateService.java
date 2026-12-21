package net.daywar.account.sponsor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import net.daywar.account.repo.AccountRepository;
import net.daywar.account.service.NicknameRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Handles ECPay streamer-donation notifications (live-stream payment link, DONATE mode). Ported from DAYWAR ver.S
 * EcpayDonateService; the patron name is matched to a platform account nickname instead of a game player.
 * Everything is verified before the database is touched: outer MerchantID, decryption, CheckMacValue, inner MerchantID,
 * RtnCode / TradeStatus, SimulatePaid. A verified notification is always answered "1|OK" (so ECPay stops resending)
 * whether or not it was credited; only a failed verification or an internal error is answered otherwise. The patron
 * name is credited only when it equals (NicknameRules.normalize) the nickname of exactly ONE active account and is not a
 * system default name. Every paid notification is stored, credited or not, so it can be credited by hand later.
 * Duplicates are stopped by the unique trade_no index, which is hit before any money moves.
 */
@Service
public class EcpayDonateService {

    private static final Logger log = LoggerFactory.getLogger(EcpayDonateService.class);
    /** Sanity bound for one payment (keeps the cumulative int total far from overflow). */
    private static final int MAX_AMOUNT_TWD = 10_000_000;

    /** Response body for ECPay; only the exact text "1|OK" stops its resends. */
    public enum Result {
        OK("1|OK"),
        BAD_MAC("0|CheckMacValueError"),
        BAD_MERCHANT("0|MerchantIdError"),
        BAD_REQUEST("0|BadRequest");

        private final String body;

        Result(String body) {
            this.body = body;
        }

        public String body() {
            return body;
        }
    }

    private final EcpayProperties ecpay;
    private final DonationRepository donations;
    private final AccountRepository accounts;
    private final SponsorCreditService creditService;
    private final TransactionTemplate tx;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public EcpayDonateService(EcpayProperties ecpay, DonationRepository donations, AccountRepository accounts,
                              SponsorCreditService creditService, TransactionTemplate tx, ObjectMapper objectMapper,
                              Clock clock) {
        this.ecpay = ecpay;
        this.donations = donations;
        this.accounts = accounts;
        this.creditService = creditService;
        this.tx = tx;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public Result handle(String outerMerchantId, String data, String checkMacValue) {
        if (!ecpay.isEnabled() || data == null || data.isBlank()) {
            return Result.BAD_REQUEST;
        }
        if (!ecpay.getMerchantId().equals(outerMerchantId)) {
            log.error("ecpay_donate_bad_outer_merchant");
            return Result.BAD_MERCHANT;
        }
        EcpayDonateCrypto.Verified verified;
        try {
            verified = EcpayDonateCrypto.decryptAndVerify(data, checkMacValue, ecpay.getHashKey(), ecpay.getHashIv());
        } catch (IllegalArgumentException ex) {
            log.warn("ecpay_donate_decrypt_failed");
            return Result.BAD_MAC;
        }
        if (verified.match() == EcpayDonateCrypto.MacMatch.NONE) {
            log.warn("ecpay_donate_bad_mac");
            return Result.BAD_MAC;
        }
        // Which Data string the signature covers is not documented by ECPay: this line tells which one it was.
        log.info("ecpay_donate_mac_ok variant={}", verified.match());
        String plaintext = verified.plaintext();
        JsonNode body;
        try {
            body = objectMapper.readTree(plaintext);
        } catch (JsonProcessingException ex) {
            body = null;
        }
        if (body == null || !body.isObject()) {
            log.error("ecpay_donate_bad_json");
            saveInvalid(null, null, null, plaintext, "bad_json");
            return Result.OK;
        }
        JsonNode order = body.path("OrderInfo");
        String merchantTradeNo = text(order, "MerchantTradeNo");
        String tradeNo = text(order, "TradeNo");
        Integer amount = integer(order.get("TradeAmt"));
        if (!ecpay.getMerchantId().equals(text(body, "MerchantID"))) {
            log.error("ecpay_donate_bad_inner_merchant tradeNo={}", safeId(tradeNo));
            saveInvalid(tradeNo, merchantTradeNo, amount, plaintext, "inner_merchant");
            return Result.OK;
        }
        Integer rtnCode = integer(body.get("RtnCode"));
        String tradeStatus = text(order, "TradeStatus");
        if (rtnCode == null || rtnCode != 1 || !"1".equals(tradeStatus)) {
            // Not stored: a row would occupy the trade_no unique index and block a later genuine payment.
            log.warn("ecpay_donate_not_paid tradeNo={} merchantTradeNo={} rtnCode={} tradeStatus={}",
                    safeId(tradeNo), safeId(merchantTradeNo), rtnCode, safeId(tradeStatus));
            return Result.OK;
        }
        if (!validId(tradeNo) || !validId(merchantTradeNo) || amount == null || amount < 1 || amount > MAX_AMOUNT_TWD) {
            log.error("ecpay_donate_invalid_fields tradeNo={} merchantTradeNo={} amount={}", safeId(tradeNo),
                    safeId(merchantTradeNo), amount);
            saveInvalid(tradeNo, merchantTradeNo, amount, plaintext, "invalid_fields");
            return Result.OK;
        }
        boolean simulated = "1".equals(text(body, "SimulatePaid"));
        Notice notice = new Notice(merchantTradeNo, tradeNo, amount, text(body, "PatronName"),
                text(body, "PatronNote"), text(order, "PaymentType"), text(order, "PaymentDate"),
                decimal(order.get("ChargeFee")), simulated, plaintext);
        if (donations.existsByTradeNo(tradeNo)) {
            log.info("ecpay_donate_duplicate tradeNo={}", tradeNo);
            return Result.OK;
        }
        try {
            tx.executeWithoutResult(status -> record(notice));
        } catch (DataIntegrityViolationException ex) {
            // A concurrent resend won the unique index: its transaction credits (or already credited) this donation.
            if (donations.existsByTradeNo(tradeNo)) {
                log.info("ecpay_donate_duplicate_concurrent tradeNo={}", tradeNo);
            } else {
                recordFailure(notice, ex);
            }
        } catch (RuntimeException ex) {
            recordFailure(notice, ex);
        }
        return Result.OK;
    }

    private record Notice(String merchantTradeNo, String tradeNo, int amount, String patronName, String patronNote,
                          String paymentType, String paymentDate, BigDecimal chargeFee, boolean simulated,
                          String payload) {

        DonationRepository.Row row(String matchStatus, UUID accountId, String errorClass) {
            return new DonationRepository.Row(merchantTradeNo, tradeNo, amount, patronName, patronNote, paymentType,
                    paymentDate, chargeFee, simulated, matchStatus, accountId, errorClass, payload);
        }
    }

    private void record(Notice n) {
        Instant now = clock.instant();
        if (n.simulated() && !ecpay.acceptsSimulatedPayments()) {
            donations.insert(n.row(DonationRepository.SIMULATED, null, null), now);
            log.warn("ecpay_donate_simulated_not_credited tradeNo={}", n.tradeNo());
            return;
        }
        String name = n.patronName() == null ? "" : NicknameRules.normalize(n.patronName());
        if (NicknameRules.isSystemDefaultName(name)) {
            // A system default name ("勇者" + 3 digits) is shared by many accounts and identifies nobody.
            donations.insert(n.row(DonationRepository.DEFAULT_NAME, null, null), now);
            log.warn("ecpay_donate_not_credited tradeNo={} amount={} matchStatus={}", n.tradeNo(), n.amount(),
                    DonationRepository.DEFAULT_NAME);
            return;
        }
        List<AccountRepository.NicknameRow> candidates = name.isEmpty() ? List.of()
                : accounts.findActiveNicknames().stream()
                        .filter(a -> a.nickname() != null && NicknameRules.normalize(a.nickname()).equals(name))
                        .toList();
        if (candidates.size() != 1) {
            String status = candidates.isEmpty() ? DonationRepository.UNMATCHED : DonationRepository.AMBIGUOUS;
            donations.insert(n.row(status, null, null), now);
            log.warn("ecpay_donate_not_credited tradeNo={} amount={} matchStatus={} nameLength={} candidates={}",
                    n.tradeNo(), n.amount(), status, name.length(), candidates.size());
            return;
        }
        UUID accountId = candidates.get(0).id();
        // The unique trade_no index is hit before any money moves: a duplicate fails here and rolls everything back.
        donations.insert(n.row(DonationRepository.MATCHED, accountId, null), now);
        creditService.creditDonation(accountId, n.amount(), n.tradeNo(), now);
        log.info("ecpay_donate_credited tradeNo={} account={} amount={}", n.tradeNo(), accountId, n.amount());
    }

    /**
     * A credit that failed for a reason other than a duplicate: the transaction is rolled back, so a fresh one records an
     * ERROR row (error class only) and the notification is still answered 1|OK, which stops ECPay's resend loop. The row
     * is meant for manual follow-up (platform/account/sql/manual-credit-donation.sql).
     */
    private void recordFailure(Notice n, RuntimeException ex) {
        log.error("ecpay_donate_credit_failed tradeNo={} errorClass={}", n.tradeNo(), ex.getClass().getSimpleName(), ex);
        try {
            tx.executeWithoutResult(status -> donations.insert(
                    n.row(DonationRepository.ERROR, null, ex.getClass().getSimpleName()), clock.instant()));
        } catch (DataIntegrityViolationException dup) {
            log.warn("ecpay_donate_error_row_exists tradeNo={}", n.tradeNo());
        }
    }

    /**
     * Verified but unusable notification: kept as an INVALID row (payload is the decrypted Data, never the signature) so
     * it can be investigated. Ids are stored only when they are plain alphanumerics of the allowed length.
     */
    private void saveInvalid(String tradeNo, String merchantTradeNo, Integer amount, String plaintext, String reason) {
        String tn = validId(tradeNo) ? tradeNo : null;
        String mtn = validId(merchantTradeNo) ? merchantTradeNo : null;
        if (tn != null && donations.existsByTradeNo(tn)) {
            return;
        }
        try {
            tx.executeWithoutResult(status -> donations.insert(new DonationRepository.Row(mtn, tn, amount, null, null,
                    null, null, null, false, DonationRepository.INVALID, null, reason, plaintext), clock.instant()));
        } catch (DataIntegrityViolationException dup) {
            log.info("ecpay_donate_invalid_row_exists tradeNo={}", tn);
        }
    }

    /** Log-safe id: only plain alphanumerics of the allowed length are printed. */
    private static String safeId(String value) {
        return validId(value) ? value : "?";
    }

    private static boolean validId(String value) {
        return value != null && value.matches("[0-9A-Za-z]{1,20}");
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static Integer integer(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        return EcpayNotifyService.parseInt(value.asText());
    }

    private static BigDecimal decimal(JsonNode value) {
        return value == null || value.isNull() ? null : EcpayNotifyService.parseDecimal(value.asText());
    }
}
