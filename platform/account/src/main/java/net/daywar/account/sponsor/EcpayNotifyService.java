package net.daywar.account.sponsor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Handles ECPay server notifications (ReturnURL = the only crediting path besides the QueryTradeInfo compensation, and
 * PaymentInfoURL = ATM number issued). Verification (CheckMacValue, MerchantID) runs before any DB access; the order
 * is then locked so resends and concurrent notifications credit at most once. Ported from DAYWAR ver.S.
 */
@Service
public class EcpayNotifyService {

    private static final Logger log = LoggerFactory.getLogger(EcpayNotifyService.class);
    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final DateTimeFormatter EXPIRE_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final int RTN_CODE_PAID = 1;
    private static final int RTN_CODE_ATM_NUMBER_ISSUED = 2;

    /** Response body for ECPay; only the exact text "1|OK" stops its resends. */
    public enum Result {
        OK("1|OK"),
        BAD_MAC("0|CheckMacValueError"),
        BAD_MERCHANT("0|MerchantIdError"),
        ORDER_NOT_FOUND("0|OrderNotFound");

        private final String body;

        Result(String body) {
            this.body = body;
        }

        public String body() {
            return body;
        }
    }

    private final EcpayProperties ecpay;
    private final SponsorOrderRepository orders;
    private final SponsorCreditService creditService;
    private final TransactionTemplate tx;
    private final Clock clock;

    public EcpayNotifyService(EcpayProperties ecpay, SponsorOrderRepository orders, SponsorCreditService creditService,
                              TransactionTemplate tx, Clock clock) {
        this.ecpay = ecpay;
        this.orders = orders;
        this.creditService = creditService;
        this.tx = tx;
        this.clock = clock;
    }

    /** True when the form carries a valid CheckMacValue (used by the browser order-result redirect for logging only). */
    public boolean isAuthentic(Map<String, String> form) {
        return ecpay.isEnabled() && EcpayCheckMac.verify(form, ecpay.getHashKey(), ecpay.getHashIv());
    }

    public Result handleReturn(Map<String, String> form) {
        Result rejected = precheck(form);
        if (rejected != null) {
            return rejected;
        }
        return tx.execute(status -> applyReturn(form));
    }

    public Result handlePaymentInfo(Map<String, String> form) {
        Result rejected = precheck(form);
        if (rejected != null) {
            return rejected;
        }
        return tx.execute(status -> applyPaymentInfo(form));
    }

    private Result precheck(Map<String, String> form) {
        String merchantTradeNo = form.getOrDefault("MerchantTradeNo", "");
        if (!isAuthentic(form)) {
            log.warn("ecpay_notify_bad_mac merchantTradeNo={}", safe(merchantTradeNo));
            return Result.BAD_MAC;
        }
        if (!ecpay.getMerchantId().equals(form.get("MerchantID"))) {
            log.error("ecpay_notify_bad_merchant merchantTradeNo={}", safe(merchantTradeNo));
            return Result.BAD_MERCHANT;
        }
        return null;
    }

    private Result applyReturn(Map<String, String> form) {
        String merchantTradeNo = form.get("MerchantTradeNo");
        SponsorOrder order = orders.lockByMerchantTradeNo(merchantTradeNo).orElse(null);
        if (order == null) {
            log.warn("ecpay_notify_order_not_found merchantTradeNo={}", safe(merchantTradeNo));
            return Result.ORDER_NOT_FOUND;
        }
        Instant now = clock.instant();
        Integer rtnCode = parseInt(form.get("RtnCode"));
        Integer tradeAmt = parseInt(form.get("TradeAmt"));
        if (order.getPaymentStatus() == SponsorOrder.Status.PAID) {
            // Idempotent resend / replay: count it, keep the paid payment fields untouched, credit nothing.
            order.recordResendOfPaid(now);
            orders.save(order);
            log.info("sponsor_notify_duplicate merchantTradeNo={} notifyCount={}", merchantTradeNo,
                    order.getNotifyCount());
            return Result.OK;
        }
        order.recordNotification(payloadWithoutMac(form), form.get("TradeNo"), form.get("PaymentType"), rtnCode,
                form.get("RtnMsg"), tradeAmt, parseDecimal(form.get("PaymentTypeChargeFee")), now);
        Result result = decideReturn(order, form, rtnCode, tradeAmt, now);
        if (order.getPaymentStatus() != SponsorOrder.Status.PAID) {
            orders.save(order);
        }
        return result;
    }

    private Result decideReturn(SponsorOrder order, Map<String, String> form, Integer rtnCode, Integer tradeAmt,
                                Instant now) {
        String merchantTradeNo = order.getMerchantTradeNo();
        if (order.isManualFailure()) {
            log.error("sponsor_notify_on_manual_failure merchantTradeNo={} reason={}", merchantTradeNo,
                    order.getFailureReason());
            return Result.OK;
        }
        if (!order.getMerchantId().equals(form.get("MerchantID"))) {
            order.markFailed(SponsorOrder.MERCHANT_MISMATCH, now);
            log.error("sponsor_merchant_mismatch merchantTradeNo={}", merchantTradeNo);
            return Result.OK;
        }
        if (rtnCode == null || rtnCode != RTN_CODE_PAID) {
            if (order.getPaymentStatus() == SponsorOrder.Status.CREATED
                    || order.getPaymentStatus() == SponsorOrder.Status.AWAITING_PAYMENT) {
                order.markFailed(SponsorOrder.RTN_CODE_PREFIX + (rtnCode == null ? "NA" : rtnCode), now);
            }
            log.info("sponsor_notify_not_paid merchantTradeNo={} rtnCode={}", merchantTradeNo, rtnCode);
            return Result.OK;
        }
        if ("1".equals(form.get("SimulatePaid"))) {
            order.markSimulated(now);
            if (!ecpay.acceptsSimulatedPayments()) {
                order.markFailed(SponsorOrder.SIMULATED_IN_PROD, now);
                log.warn("sponsor_simulated_in_prod merchantTradeNo={}", merchantTradeNo);
                return Result.OK;
            }
        }
        if (tradeAmt == null || tradeAmt != order.getAmountTwd()) {
            order.markFailed(SponsorOrder.AMOUNT_MISMATCH, now);
            log.error("sponsor_amount_mismatch merchantTradeNo={} expected={} received={}", merchantTradeNo,
                    order.getAmountTwd(), tradeAmt);
            return Result.OK;
        }
        if (!order.getAccountId().toString().equals(form.get("CustomField1"))) {
            order.markFailed(SponsorOrder.ACCOUNT_MISMATCH, now);
            log.error("sponsor_account_mismatch merchantTradeNo={}", merchantTradeNo);
            return Result.OK;
        }
        creditService.credit(order, now);
        return Result.OK;
    }

    private Result applyPaymentInfo(Map<String, String> form) {
        String merchantTradeNo = form.get("MerchantTradeNo");
        SponsorOrder order = orders.lockByMerchantTradeNo(merchantTradeNo).orElse(null);
        if (order == null) {
            log.warn("ecpay_notify_order_not_found merchantTradeNo={}", safe(merchantTradeNo));
            return Result.ORDER_NOT_FOUND;
        }
        Instant now = clock.instant();
        Integer rtnCode = parseInt(form.get("RtnCode"));
        if (order.getPaymentStatus() == SponsorOrder.Status.PAID) {
            order.recordResendOfPaid(now);
            orders.save(order);
            return Result.OK;
        }
        order.recordNotification(payloadWithoutMac(form), form.get("TradeNo"), form.get("PaymentType"), rtnCode,
                form.get("RtnMsg"), order.getTradeAmt(), null, now);
        if (rtnCode != null && rtnCode == RTN_CODE_ATM_NUMBER_ISSUED
                && order.getPaymentStatus() == SponsorOrder.Status.CREATED) {
            order.markAwaitingPayment(form.get("BankCode"), form.get("vAccount"), parseExpireDate(form.get("ExpireDate")),
                    now);
            log.info("sponsor_awaiting_payment merchantTradeNo={}", merchantTradeNo);
        }
        orders.save(order);
        return Result.OK;
    }

    /** ATM ExpireDate is a Taipei calendar day (yyyy/MM/dd) valid through 23:59; stored as the end of that day. */
    static Instant parseExpireDate(String expireDate) {
        if (expireDate == null) {
            return null;
        }
        try {
            return LocalDate.parse(expireDate.trim(), EXPIRE_DATE).atTime(LocalTime.of(23, 59, 59, 999_000_000))
                    .atZone(TAIPEI).toInstant();
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /** The received form without CheckMacValue (and therefore without any key material) as stored for audit. */
    static String payloadWithoutMac(Map<String, String> form) {
        return new TreeMap<>(form).entrySet().stream()
                .filter(entry -> !EcpayCheckMac.FIELD.equalsIgnoreCase(entry.getKey()))
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining("&"));
    }

    static Integer parseInt(String value) {
        try {
            return value == null ? null : Integer.valueOf(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static BigDecimal parseDecimal(String value) {
        try {
            return value == null || value.isBlank() ? null : new BigDecimal(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Log-safe form of an untrusted value: restricted to the trade-no alphabet and length. */
    private static String safe(String value) {
        return value != null && value.matches("[0-9A-Za-z]{1,20}") ? value : "?";
    }
}
