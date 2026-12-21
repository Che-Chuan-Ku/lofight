package net.daywar.account.sponsor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.daywar.account.web.ApiException;
import net.daywar.account.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sponsor order creation (server-side amount, CheckMacValue signed fields), order status and the lazy QueryTradeInfo
 * compensation (no scheduler; the status endpoint is polled by the sponsor page). Ported from DAYWAR ver.S
 * TopupService; the order belongs to a platform account instead of a game player.
 */
@Service
public class SponsorService {

    private static final Logger log = LoggerFactory.getLogger(SponsorService.class);
    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final DateTimeFormatter TRADE_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss")
            .withZone(TAIPEI);
    private static final int MAX_TRADE_NO_ATTEMPTS = 3;
    private static final Duration FIRST_QUERY_DELAY = Duration.ofMinutes(10);
    private static final String TRADE_STATUS_PAID = "1";
    private static final String TRADE_STATUS_UNPAID = "0";
    private static final String TRADE_STATUS_NOT_ESTABLISHED = "10200095";
    /** Callback prefix on the public origin; /api/acct/** is routed to this service by the edge gateway. */
    public static final String CALLBACK_PREFIX = "/api/acct/v1/payments/ecpay";
    /** Where the browser lands after ECPay (ClientBackURL and the OrderResultURL redirect). */
    public static final String RESULT_PAGE = "/sponsor.html";

    private final SponsorOrderRepository orders;
    private final SponsorCreditService creditService;
    private final EcpayGateway gateway;
    private final EcpayProperties ecpay;
    private final SponsorProperties sponsor;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SponsorService(SponsorOrderRepository orders, SponsorCreditService creditService, EcpayGateway gateway,
                          EcpayProperties ecpay, SponsorProperties sponsor, TransactionTemplate tx, Clock clock) {
        this.orders = orders;
        this.creditService = creditService;
        this.gateway = gateway;
        this.ecpay = ecpay;
        this.sponsor = sponsor;
        this.tx = tx;
        this.clock = clock;
    }

    public record PlanView(String id, int amountTwd) {
    }

    /** Own sponsorship of the caller: cumulative paid TWD and the derived tier. */
    public record MySponsorship(int totalTwd, int sponsorTier) {
    }

    /**
     * GET /sponsor: mode AIO (plans listed when open) or DONATE (streamer link donateUrl, no plans); me is null when
     * signed out. donateUrl is null outside DONATE mode.
     */
    public record Status(boolean enabled, String mode, String donateUrl, List<PlanView> plans, MySponsorship me) {
    }

    public static final String MODE_AIO = "AIO";
    public static final String MODE_DONATE = "DONATE";

    public record Checkout(String action, String method, Map<String, String> fields) {
    }

    public record OrderCreated(String orderNo, String planId, int amountTwd, String status, Checkout checkout) {
    }

    public record OrderDetail(String orderNo, String planId, int amountTwd, String status, Instant paymentExpireAt,
                              Instant paidAt, int totalTwd, int sponsorTier) {
    }

    public Status status(UUID accountIdOrNull) {
        boolean enabled = ecpay.isEnabled();
        boolean donate = enabled && ecpay.isDonateMode();
        List<PlanView> plans = enabled && !donate
                ? sponsor.getPlans().stream().map(p -> new PlanView(p.getId(), p.getAmountTwd())).toList()
                : List.of();
        MySponsorship me = accountIdOrNull == null ? null : mine(accountIdOrNull);
        return new Status(enabled, donate ? MODE_DONATE : MODE_AIO, donate ? ecpay.getDonateUrl() : null, plans, me);
    }

    public MySponsorship mine(UUID accountId) {
        int total = orders.sponsoredTotal(accountId);
        return new MySponsorship(total, sponsor.tierOf(total));
    }

    /**
     * Check order: plan id (act000 / act021) -> open (act020) -> AIO mode (act023) -> open-order limit (act022) -> create. Rejected requests
     * write nothing. The caller is an active, signed-in account (checked by the controller).
     */
    public OrderCreated create(UUID accountId, String planId) {
        if (planId == null || planId.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        SponsorProperties.Plan plan = sponsor.findPlan(planId)
                .orElseThrow(() -> new ApiException(ErrorCode.SPONSOR_INVALID_PLAN));
        if (!ecpay.isEnabled()) {
            throw new ApiException(ErrorCode.SPONSOR_NOT_OPEN);
        }
        if (ecpay.isDonateMode()) {
            throw new ApiException(ErrorCode.SPONSOR_DONATE_MODE);
        }
        return tx.execute(status -> {
            // Serialize one account's order creation so the open-order limit cannot be raced.
            if (!orders.lockAccount(accountId)) {
                throw new ApiException(ErrorCode.UNAUTHORIZED);
            }
            Instant now = clock.instant();
            if (orders.countOpenSince(accountId, now.minus(sponsor.getOpenOrderWindow())) >= sponsor.getMaxOpenOrders()) {
                throw new ApiException(ErrorCode.SPONSOR_TOO_MANY_OPEN_ORDERS);
            }
            String tradeNo = insertWithFreshTradeNo(accountId, plan, now);
            log.info("sponsor_order_created account={} merchantTradeNo={} amountTwd={}", accountId, tradeNo,
                    plan.getAmountTwd());
            return new OrderCreated(tradeNo, plan.getId(), plan.getAmountTwd(), SponsorOrder.Status.CREATED.name(),
                    checkoutOf(accountId, tradeNo, plan, now));
        });
    }

    private String insertWithFreshTradeNo(UUID accountId, SponsorProperties.Plan plan, Instant now) {
        for (int attempt = 1; attempt <= MAX_TRADE_NO_ATTEMPTS; attempt++) {
            String tradeNo = MerchantTradeNos.generate(now);
            if (orders.insert(accountId, tradeNo, plan.getId(), plan.getAmountTwd(), ecpay.getEnv(), ecpay.getMerchantId(),
                    now)) {
                return tradeNo;
            }
            log.warn("sponsor_trade_no_collision attempt={}", attempt);
        }
        throw new IllegalStateException("Could not generate a unique MerchantTradeNo");
    }

    Checkout checkoutOf(UUID accountId, String tradeNo, SponsorProperties.Plan plan, Instant now) {
        String base = ecpay.getPublicBaseUrl();
        String callbacks = base + CALLBACK_PREFIX;
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("MerchantID", ecpay.getMerchantId());
        fields.put("MerchantTradeNo", tradeNo);
        fields.put("MerchantTradeDate", TRADE_DATE.format(now));
        fields.put("PaymentType", "aio");
        fields.put("TotalAmount", String.valueOf(plan.getAmountTwd()));
        fields.put("TradeDesc", "DAYWAR sponsorship");
        fields.put("ItemName", "DAYWAR 贊助 NT$" + plan.getAmountTwd());
        fields.put("ReturnURL", callbacks + "/return");
        fields.put("ChoosePayment", "ALL");
        fields.put("IgnorePayment", ecpay.getIgnorePayment());
        fields.put("EncryptType", "1");
        // The account id rides along and is verified on every callback / query result (ACCOUNT_MISMATCH otherwise).
        fields.put("CustomField1", accountId.toString());
        fields.put("CustomField2", plan.getId());
        fields.put("NeedExtraPaidInfo", "N");
        if (ecpay.isOrderResultEnabled()) {
            fields.put("OrderResultURL", callbacks + "/order-result");
        }
        fields.put("ClientBackURL", base + RESULT_PAGE + "?order=" + tradeNo);
        fields.put("PaymentInfoURL", callbacks + "/payment-info");
        fields.put("ExpireDate", String.valueOf(ecpay.getAtmExpireDays()));
        fields.put(EcpayCheckMac.FIELD, EcpayCheckMac.compute(fields, ecpay.getHashKey(), ecpay.getHashIv()));
        return new Checkout(ecpay.baseUrl() + ecpay.getAioPath(), "POST", fields);
    }

    /**
     * Order status for its owner (act014 for unknown or foreign orders). May run one QueryTradeInfo compensation; the
     * external call is made outside any DB transaction.
     */
    public OrderDetail get(UUID accountId, String merchantTradeNo) {
        if (!MerchantTradeNos.isValid(merchantTradeNo)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        Boolean shouldQuery = tx.execute(status -> decideQuery(accountId, merchantTradeNo));
        if (Boolean.TRUE.equals(shouldQuery)) {
            EcpayGateway.QueryResult result = gateway.queryTradeInfo(merchantTradeNo);
            tx.executeWithoutResult(status -> applyQueryResult(merchantTradeNo, result));
        }
        SponsorOrder order = owned(accountId, orders.findByMerchantTradeNo(merchantTradeNo));
        int total = orders.sponsoredTotal(accountId);
        return new OrderDetail(order.getMerchantTradeNo(), order.getPlanId(), order.getAmountTwd(),
                order.getPaymentStatus().name(), order.getPaymentExpireAt(), order.getPaidAt(), total,
                sponsor.tierOf(total));
    }

    private boolean decideQuery(UUID accountId, String merchantTradeNo) {
        SponsorOrder order = owned(accountId, orders.lockByMerchantTradeNo(merchantTradeNo));
        Instant now = clock.instant();
        if (!ecpay.isEnabled() || !dueForQuery(order, now)) {
            return false;
        }
        order.markQueried(now);
        orders.save(order);
        return true;
    }

    private boolean dueForQuery(SponsorOrder order, Instant now) {
        boolean rateOk = order.getLastQueriedAt() == null
                || !now.isBefore(order.getLastQueriedAt().plus(ecpay.getQueryMinInterval()));
        if (!rateOk) {
            return false;
        }
        return switch (order.getPaymentStatus()) {
            case CREATED -> !now.isBefore(order.getCreatedAt().plus(FIRST_QUERY_DELAY));
            case AWAITING_PAYMENT -> order.getPaymentExpireAt() != null
                    && now.isAfter(order.getPaymentExpireAt().plus(sponsor.getAwaitingGrace()));
            default -> false;
        };
    }

    private void applyQueryResult(String merchantTradeNo, EcpayGateway.QueryResult result) {
        SponsorOrder order = orders.lockByMerchantTradeNo(merchantTradeNo).orElseThrow();
        Instant now = clock.instant();
        if (result.forbidden()) {
            // HTTP 403 = queried too fast: push the next allowed query out to now + backoff (30 min).
            order.markQueried(now.plus(ecpay.getQueryForbiddenBackoff()).minus(ecpay.getQueryMinInterval()));
            orders.save(order);
            return;
        }
        SponsorOrder.Status status = order.getPaymentStatus();
        if (status != SponsorOrder.Status.CREATED && status != SponsorOrder.Status.AWAITING_PAYMENT) {
            return;
        }
        Map<String, String> fields = result.fields().orElse(null);
        if (fields == null) {
            log.warn("sponsor_query_no_response merchantTradeNo={}", merchantTradeNo);
            return;
        }
        if (!EcpayCheckMac.verify(fields, ecpay.getHashKey(), ecpay.getHashIv())
                || !merchantTradeNo.equals(fields.get("MerchantTradeNo"))
                || !ecpay.getMerchantId().equals(fields.get("MerchantID"))) {
            log.warn("sponsor_query_bad_response merchantTradeNo={}", merchantTradeNo);
            return;
        }
        String tradeStatus = fields.getOrDefault("TradeStatus", "");
        boolean pastCreatedWindow = !now.isBefore(order.getCreatedAt().plus(sponsor.getCreatedExpireAfter()));
        if (TRADE_STATUS_PAID.equals(tradeStatus)) {
            creditFromQuery(order, fields, now);
            return;
        } else if (status == SponsorOrder.Status.AWAITING_PAYMENT) {
            order.markExpired(now);
        } else if (TRADE_STATUS_NOT_ESTABLISHED.equals(tradeStatus)) {
            if (pastCreatedWindow) {
                order.markFailed(SponsorOrder.NOT_ESTABLISHED, now);
            }
        } else if (TRADE_STATUS_UNPAID.equals(tradeStatus) && pastCreatedWindow) {
            order.markExpired(now);
        }
        orders.save(order);
    }

    private void creditFromQuery(SponsorOrder order, Map<String, String> fields, Instant now) {
        String merchantTradeNo = order.getMerchantTradeNo();
        Integer tradeAmt = EcpayNotifyService.parseInt(fields.get("TradeAmt"));
        // Keep the reconciliation columns filled like the ReturnURL path does.
        order.recordQueryResult(fields.get("TradeNo"), fields.get("PaymentType"), tradeAmt,
                EcpayNotifyService.parseDecimal(fields.get("PaymentTypeChargeFee")), now);
        if ("1".equals(fields.get("SimulatePaid"))) {
            order.markSimulated(now);
            if (!ecpay.acceptsSimulatedPayments()) {
                order.markFailed(SponsorOrder.SIMULATED_IN_PROD, now);
                orders.save(order);
                log.warn("sponsor_simulated_in_prod merchantTradeNo={}", merchantTradeNo);
                return;
            }
        }
        if (tradeAmt == null || tradeAmt != order.getAmountTwd()) {
            order.markFailed(SponsorOrder.AMOUNT_MISMATCH, now);
            orders.save(order);
            log.error("sponsor_amount_mismatch merchantTradeNo={} expected={} received={}", merchantTradeNo,
                    order.getAmountTwd(), tradeAmt);
            return;
        }
        if (!order.getAccountId().toString().equals(fields.get("CustomField1"))) {
            order.markFailed(SponsorOrder.ACCOUNT_MISMATCH, now);
            orders.save(order);
            log.error("sponsor_account_mismatch merchantTradeNo={}", merchantTradeNo);
            return;
        }
        creditService.credit(order, now);
    }

    /** act014 for unknown and foreign orders alike (no enumeration of other accounts' orders). */
    private static SponsorOrder owned(UUID accountId, Optional<SponsorOrder> order) {
        return order.filter(o -> o.getAccountId().equals(accountId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }
}
