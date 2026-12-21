package net.daywar.account;

import static net.daywar.account.TestSupport.freshEmail;
import static net.daywar.account.TestSupport.freshIp;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jwt.SignedJWT;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import net.daywar.account.TestSupport.Api;
import net.daywar.account.TestSupport.RawResp;
import net.daywar.account.TestSupport.Resp;
import net.daywar.account.service.AbuseGuard;
import net.daywar.account.sponsor.EcpayCheckMac;
import net.daywar.account.sponsor.EcpayGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Sponsorship end to end over real HTTP and PostgreSQL (stage mode, public ECPay test merchant). ECPay itself is
 * played by the test: callbacks are signed with the public stage key; QueryTradeInfo is a stub.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({TestSupport.GoogleStubConfig.class, SponsorApiTest.Stubs.class})
class SponsorApiTest {

    static final String MERCHANT = "3002607";
    static final String HASH_KEY = "pwFHCqoQZGmho4w6";
    static final String HASH_IV = "EkRm7iFT261dpevs";

    /** Clock the test can move forward (QueryTradeInfo compensation waits 10 minutes after creation). */
    static final class MutableClock extends Clock {
        private volatile Duration offset = Duration.ZERO;

        void advance(Duration d) {
            offset = offset.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(offset);
        }
    }

    /** QueryTradeInfo stub: scripted per trade number, counts calls; never touches the network. */
    static final class StubGateway implements EcpayGateway {
        final Map<String, Map<String, String>> scripted = new ConcurrentHashMap<>();
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public QueryResult queryTradeInfo(String merchantTradeNo) {
            calls.incrementAndGet();
            Map<String, String> fields = scripted.get(merchantTradeNo);
            return fields == null ? QueryResult.failure() : QueryResult.of(fields);
        }
    }

    @TestConfiguration
    static class Stubs {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }

        @Bean
        @Primary
        StubGateway stubGateway() {
            return new StubGateway();
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    AbuseGuard guard;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StubGateway gateway;

    @Autowired
    MutableClock clock;

    Api api;

    @BeforeEach
    void setUp() {
        api = new Api(port);
        guard.reset();
    }

    record Member(String accessToken, String refreshCookie, String id) {
    }

    private Member signUp() {
        Resp r = api.register(freshEmail(), "correct-horse-8", freshIp());
        assertThat(r.status()).isEqualTo(201);
        return new Member(r.accessToken(), r.refreshCookie(), r.body().path("data").path("account").path("id").asText());
    }

    private Resp createOrder(String token, String planId) {
        return api.send("POST", "/sponsor/orders", planId == null ? "{}" : Map.of("planId", planId),
                "Authorization", token == null ? null : "Bearer " + token);
    }

    private JsonNode createOk(Member m, String planId) {
        Resp r = createOrder(m.accessToken(), planId);
        assertThat(r.status()).as(r.body() == null ? "" : r.body().toString()).isEqualTo(201);
        return r.body().path("data");
    }

    /** A signed, paid ReturnURL notification for the order; overrides replace or add fields before signing. */
    static Map<String, String> paidForm(JsonNode order, String accountId, Map<String, String> overrides) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("CustomField1", accountId);
        f.put("CustomField2", order.path("planId").asText());
        f.put("CustomField3", "");
        f.put("CustomField4", "");
        f.put("MerchantID", MERCHANT);
        f.put("MerchantTradeNo", order.path("orderNo").asText());
        f.put("PaymentDate", "2026/12/15 12:26:09");
        f.put("PaymentType", "TWQR_OPAY");
        f.put("PaymentTypeChargeFee", "1");
        f.put("RtnCode", "1");
        f.put("RtnMsg", "交易成功");
        f.put("SimulatePaid", "0");
        f.put("StoreID", "");
        f.put("TradeAmt", String.valueOf(order.path("amountTwd").asInt()));
        f.put("TradeDate", "2026/12/15 12:25:00");
        f.put("TradeNo", "2612151225000001");
        f.putAll(overrides);
        f.put("CheckMacValue", EcpayCheckMac.compute(f, HASH_KEY, HASH_IV));
        return f;
    }

    private RawResp notifyReturn(Map<String, String> form) {
        return api.postForm("/payments/ecpay/return", form);
    }

    private Map<String, Object> row(String tradeNo) {
        return jdbc.queryForMap("SELECT payment_status, failure_reason, notify_count, is_simulated, trade_no "
                + "FROM sponsor_orders WHERE merchant_trade_no = ?", tradeNo);
    }

    private int total(String accountId) {
        return jdbc.queryForObject("SELECT sponsored_total_twd FROM accounts WHERE id = ?::uuid", Integer.class, accountId);
    }

    private static Object claim(String token, String name) throws Exception {
        return SignedJWT.parse(token).getJWTClaimsSet().getClaim(name);
    }

    // ---- Status ---------------------------------------------------------------------------------------------

    @Test
    void statusListsTheFourPlansAndMyTierOnlyWhenSignedIn() {
        Resp anon = api.send("GET", "/sponsor", null);
        assertThat(anon.status()).isEqualTo(200);
        JsonNode d = anon.body().path("data");
        assertThat(d.path("enabled").asBoolean()).isTrue();
        // ECPAY_DONATE_URL unset: AIO mode, no streamer link.
        assertThat(d.path("mode").asText()).isEqualTo("AIO");
        assertThat(d.path("donateUrl").isNull()).isTrue();
        assertThat(d.path("plans").findValuesAsText("id")).containsExactly("TWD_10", "TWD_50", "TWD_120", "TWD_200");
        assertThat(d.path("plans").findValues("amountTwd").stream().map(JsonNode::asInt)).containsExactly(10, 50, 120, 200);
        assertThat(d.path("me").isNull()).isTrue();
        assertThat(anon.headers().get("cache-control")).anyMatch(v -> v.contains("no-store"));

        Member m = signUp();
        JsonNode me = api.send("GET", "/sponsor", null, "Authorization", "Bearer " + m.accessToken())
                .body().path("data").path("me");
        assertThat(me.path("totalTwd").asInt()).isZero();
        assertThat(me.path("sponsorTier").asInt()).isZero();
        // A bad token on the public status endpoint is not an error, just "signed out".
        assertThat(api.send("GET", "/sponsor", null, "Authorization", "Bearer nope").body().path("data").path("me").isNull())
                .isTrue();
    }

    @Test
    void newTokensCarrySponsorTierZero() throws Exception {
        Member m = signUp();
        assertThat(claim(m.accessToken(), "sponsorTier")).isEqualTo(0L);
        assertThat(api.me(m.accessToken()).body().path("data").path("sponsorTier").asInt()).isZero();
    }

    // ---- Order creation -------------------------------------------------------------------------------------

    @Test
    void orderCreationRequiresAToken() {
        Resp none = createOrder(null, "TWD_10");
        assertThat(none.status()).isEqualTo(401);
        assertThat(none.code()).isEqualTo("act011");
        Resp bad = createOrder("not-a-token", "TWD_10");
        assertThat(bad.status()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sponsor_orders WHERE plan_id = 'TWD_10' AND account_id IS NULL",
                Integer.class)).isZero();
    }

    @Test
    void planMustBeOneOfThePresets() {
        Member m = signUp();
        Resp missing = createOrder(m.accessToken(), null);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.code()).isEqualTo("act000");
        Resp unknown = createOrder(m.accessToken(), "TWD_99");
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(unknown.code()).isEqualTo("act021");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sponsor_orders WHERE account_id = ?::uuid", Integer.class,
                m.id())).isZero();
    }

    @Test
    void createdOrderCarriesASignedCheckoutBoundToTheAccount() {
        Member m = signUp();
        Resp r = createOrder(m.accessToken(), "TWD_10");
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.headers().get("location")).anyMatch(v -> v.startsWith("/api/acct/v1/sponsor/orders/DW"));
        JsonNode d = r.body().path("data");
        String no = d.path("orderNo").asText();
        assertThat(no).matches("^DW\\d{12}[0-9A-Z]{6}$");
        assertThat(d.path("amountTwd").asInt()).isEqualTo(10);
        assertThat(d.path("status").asText()).isEqualTo("CREATED");
        JsonNode c = d.path("checkout");
        assertThat(c.path("action").asText()).isEqualTo("https://payment-stage.ecpay.com.tw/Cashier/AioCheckOut/V5");
        assertThat(c.path("method").asText()).isEqualTo("POST");
        Map<String, String> fields = new LinkedHashMap<>();
        c.path("fields").fields().forEachRemaining(e -> fields.put(e.getKey(), e.getValue().asText()));
        assertThat(EcpayCheckMac.verify(fields, HASH_KEY, HASH_IV)).isTrue();
        assertThat(fields).containsEntry("MerchantID", MERCHANT).containsEntry("MerchantTradeNo", no)
                .containsEntry("TotalAmount", "10").containsEntry("CustomField1", m.id())
                .containsEntry("ReturnURL", "https://daywar.net/api/acct/v1/payments/ecpay/return")
                .containsEntry("PaymentInfoURL", "https://daywar.net/api/acct/v1/payments/ecpay/payment-info")
                .containsEntry("OrderResultURL", "https://daywar.net/api/acct/v1/payments/ecpay/order-result")
                .containsEntry("ClientBackURL", "https://daywar.net/sponsor.html?order=" + no);
        assertThat(fields.get("IgnorePayment")).contains("CVS").contains("BARCODE");
        assertThat(r.body().toString()).doesNotContain(HASH_KEY).doesNotContain(HASH_IV);
        assertThat(row(no).get("payment_status")).isEqualTo("CREATED");
        assertThat(total(m.id())).isZero();
    }

    @Test
    void atMostThreeOpenOrdersPerThirtyMinutes() {
        Member m = signUp();
        for (int i = 0; i < 3; i++) {
            createOk(m, "TWD_10");
        }
        Resp fourth = createOrder(m.accessToken(), "TWD_50");
        assertThat(fourth.status()).isEqualTo(429);
        assertThat(fourth.code()).isEqualTo("act022");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sponsor_orders WHERE account_id = ?::uuid", Integer.class,
                m.id())).isEqualTo(3);
    }

    // ---- ReturnURL ------------------------------------------------------------------------------------------

    @Test
    void badCheckMacValueIsRejectedAndNothingIsWritten() {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_10");
        Map<String, String> form = paidForm(order, m.id(), Map.of());
        form.put("TradeAmt", "1000");
        RawResp r = notifyReturn(form);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body()).isEqualTo("0|CheckMacValueError");
        Map<String, Object> row = row(order.path("orderNo").asText());
        assertThat(row.get("payment_status")).isEqualTo("CREATED");
        assertThat(row.get("notify_count")).isEqualTo(0);
        assertThat(row.get("trade_no")).isNull();
        assertThat(total(m.id())).isZero();

        Map<String, String> noMac = paidForm(order, m.id(), Map.of());
        noMac.remove("CheckMacValue");
        assertThat(notifyReturn(noMac).body()).isEqualTo("0|CheckMacValueError");
        assertThat(row(order.path("orderNo").asText()).get("notify_count")).isEqualTo(0);
    }

    @Test
    void wrongMerchantIsRejectedAndNothingIsWritten() {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_10");
        RawResp r = notifyReturn(paidForm(order, m.id(), Map.of("MerchantID", "2000132")));
        assertThat(r.body()).isEqualTo("0|MerchantIdError");
        assertThat(row(order.path("orderNo").asText()).get("notify_count")).isEqualTo(0);
        assertThat(row(order.path("orderNo").asText()).get("payment_status")).isEqualTo("CREATED");
        assertThat(total(m.id())).isZero();
    }

    @Test
    void amountMismatchFailsTheOrderWithoutCrediting() {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_50");
        RawResp r = notifyReturn(paidForm(order, m.id(), Map.of("TradeAmt", "10")));
        assertThat(r.body()).isEqualTo("1|OK");
        Map<String, Object> row = row(order.path("orderNo").asText());
        assertThat(row.get("payment_status")).isEqualTo("FAILED");
        assertThat(row.get("failure_reason")).isEqualTo("AMOUNT_MISMATCH");
        assertThat(total(m.id())).isZero();
        // A later "correct" notification never turns a manual failure into PAID.
        assertThat(notifyReturn(paidForm(order, m.id(), Map.of())).body()).isEqualTo("1|OK");
        assertThat(row(order.path("orderNo").asText()).get("payment_status")).isEqualTo("FAILED");
        assertThat(total(m.id())).isZero();
    }

    @Test
    void wrongCustomField1FailsTheOrderWithoutCrediting() {
        Member m = signUp();
        Member other = signUp();
        JsonNode order = createOk(m, "TWD_10");
        assertThat(notifyReturn(paidForm(order, other.id(), Map.of())).body()).isEqualTo("1|OK");
        Map<String, Object> row = row(order.path("orderNo").asText());
        assertThat(row.get("payment_status")).isEqualTo("FAILED");
        assertThat(row.get("failure_reason")).isEqualTo("ACCOUNT_MISMATCH");
        assertThat(total(m.id())).isZero();
        assertThat(total(other.id())).isZero();
    }

    @Test
    void unpaidRtnCodeFailsWithoutCrediting() {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_10");
        assertThat(notifyReturn(paidForm(order, m.id(), Map.of("RtnCode", "10100058"))).body()).isEqualTo("1|OK");
        assertThat(row(order.path("orderNo").asText()).get("failure_reason")).isEqualTo("RTN_CODE_10100058");
        assertThat(total(m.id())).isZero();
    }

    @Test
    void unknownOrderAnswersOrderNotFound() {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("MerchantID", MERCHANT);
        f.put("MerchantTradeNo", "DW000000000000ZZZZZZ");
        f.put("RtnCode", "1");
        f.put("CheckMacValue", EcpayCheckMac.compute(f, HASH_KEY, HASH_IV));
        assertThat(notifyReturn(f).body()).isEqualTo("0|OrderNotFound");
    }

    @Test
    void paidNotificationCreditsAndTheNextTokenCarriesTheTier() throws Exception {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_10");
        String no = order.path("orderNo").asText();
        // No Origin, no X-DW-Auth, no token: callbacks are authenticated by CheckMacValue only.
        RawResp r = notifyReturn(paidForm(order, m.id(), Map.of()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body()).isEqualTo("1|OK");
        assertThat(row(no).get("payment_status")).isEqualTo("PAID");
        assertThat(total(m.id())).isEqualTo(10);

        JsonNode detail = api.send("GET", "/sponsor/orders/" + no, null, "Authorization", "Bearer " + m.accessToken())
                .body().path("data");
        assertThat(detail.path("status").asText()).isEqualTo("PAID");
        assertThat(detail.path("sponsorTier").asInt()).isEqualTo(1);
        assertThat(detail.path("totalTwd").asInt()).isEqualTo(10);
        assertThat(detail.path("paidAt").isNull()).isFalse();

        // The old token still says 0 (issued before the payment); the refresh carries the new tier.
        assertThat(claim(m.accessToken(), "sponsorTier")).isEqualTo(0L);
        Resp refreshed = api.refresh(m.refreshCookie());
        assertThat(refreshed.status()).isEqualTo(200);
        assertThat(claim(refreshed.accessToken(), "sponsorTier")).isEqualTo(1L);
        assertThat(refreshed.body().path("data").path("account").path("sponsorTier").asInt()).isEqualTo(1);
        assertThat(api.me(refreshed.accessToken()).body().path("data").path("sponsorTier").asInt()).isEqualTo(1);
        assertThat(refreshed.body().toString()).doesNotContain("totalTwd");
    }

    @Test
    void duplicateNotificationsCreditOnce() throws Exception {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_50");
        Map<String, String> form = paidForm(order, m.id(), Map.of());
        assertThat(notifyReturn(form).body()).isEqualTo("1|OK");
        assertThat(notifyReturn(form).body()).isEqualTo("1|OK");
        assertThat(total(m.id())).isEqualTo(50);
        assertThat(row(order.path("orderNo").asText()).get("notify_count")).isEqualTo(2);

        // Concurrent duplicates of a second order: still one credit.
        JsonNode second = createOk(m, "TWD_10");
        Map<String, String> secondForm = paidForm(second, m.id(), Map.of());
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<RawResp>> calls = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                calls.add(() -> notifyReturn(secondForm));
            }
            for (Future<RawResp> f : pool.invokeAll(calls)) {
                assertThat(f.get().body()).isEqualTo("1|OK");
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(total(m.id())).isEqualTo(60);
        assertThat(row(second.path("orderNo").asText()).get("notify_count")).isEqualTo(6);
    }

    @Test
    void tierThresholds() throws Exception {
        Member m = signUp();
        JsonNode first = createOk(m, "TWD_120");
        notifyReturn(paidForm(first, m.id(), Map.of()));
        assertThat(total(m.id())).isEqualTo(120);
        Resp r1 = api.refresh(m.refreshCookie());
        assertThat(claim(r1.accessToken(), "sponsorTier")).isEqualTo(1L);

        JsonNode second = createOk(m, "TWD_50");
        notifyReturn(paidForm(second, m.id(), Map.of()));
        assertThat(total(m.id())).isEqualTo(170);
        Resp r2 = api.refresh(r1.refreshCookie());
        assertThat(claim(r2.accessToken(), "sponsorTier")).isEqualTo(1L);

        JsonNode third = createOk(m, "TWD_50");
        notifyReturn(paidForm(third, m.id(), Map.of()));
        assertThat(total(m.id())).isEqualTo(220);
        Resp r3 = api.refresh(r2.refreshCookie());
        assertThat(claim(r3.accessToken(), "sponsorTier")).isEqualTo(2L);

        // Exactly 200 in one go is tier 2 as well (>= comparison).
        Member exact = signUp();
        JsonNode big = createOk(exact, "TWD_200");
        notifyReturn(paidForm(big, exact.id(), Map.of()));
        assertThat(api.refresh(exact.refreshCookie()).body().path("data").path("account").path("sponsorTier").asInt())
                .isEqualTo(2);
    }

    @Test
    void simulatedPaymentIsCreditedOnStageWithTheTestMerchantOptIn() {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_10");
        notifyReturn(paidForm(order, m.id(), Map.of("SimulatePaid", "1")));
        Map<String, Object> row = row(order.path("orderNo").asText());
        assertThat(row.get("payment_status")).isEqualTo("PAID");
        assertThat(row.get("is_simulated")).isEqualTo(true);
        assertThat(total(m.id())).isEqualTo(10);
    }

    // ---- PaymentInfoURL (ATM) -------------------------------------------------------------------------------

    @Test
    void atmNumberMovesTheOrderToAwaitingPaymentWithoutCrediting() {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_10");
        Map<String, String> f = new LinkedHashMap<>();
        f.put("MerchantID", MERCHANT);
        f.put("MerchantTradeNo", order.path("orderNo").asText());
        f.put("RtnCode", "2");
        f.put("RtnMsg", "Get VirtualAccount Succeeded");
        f.put("TradeNo", "2612151225000009");
        f.put("PaymentType", "ATM_TAISHIN");
        f.put("BankCode", "812");
        f.put("vAccount", "9103522850");
        f.put("ExpireDate", "2026/12/16");
        f.put("CustomField1", m.id());
        f.put("CheckMacValue", EcpayCheckMac.compute(f, HASH_KEY, HASH_IV));
        RawResp r = api.postForm("/payments/ecpay/payment-info", f);
        assertThat(r.body()).isEqualTo("1|OK");
        assertThat(row(order.path("orderNo").asText()).get("payment_status")).isEqualTo("AWAITING_PAYMENT");
        assertThat(total(m.id())).isZero();
        JsonNode detail = api.send("GET", "/sponsor/orders/" + order.path("orderNo").asText(), null,
                "Authorization", "Bearer " + m.accessToken()).body().path("data");
        assertThat(detail.path("status").asText()).isEqualTo("AWAITING_PAYMENT");
        assertThat(detail.path("paymentExpireAt").isNull()).isFalse();
    }

    // ---- Browser return -------------------------------------------------------------------------------------

    @Test
    void orderResultRedirectsToTheSponsorPageOnly() {
        RawResp ok = api.postForm("/payments/ecpay/order-result", Map.of("MerchantTradeNo", "DW261215120000ABCDEF"));
        assertThat(ok.status()).isEqualTo(303);
        assertThat(ok.location()).isEqualTo("/sponsor.html?order=DW261215120000ABCDEF");
        RawResp evil = api.postForm("/payments/ecpay/order-result", Map.of("MerchantTradeNo", "https://evil.example"));
        assertThat(evil.status()).isEqualTo(303);
        assertThat(evil.location()).isEqualTo("/sponsor.html");
    }

    // ---- Order status ---------------------------------------------------------------------------------------

    @Test
    void foreignAndUnknownOrdersLookTheSame() {
        Member owner = signUp();
        Member other = signUp();
        String no = createOk(owner, "TWD_10").path("orderNo").asText();
        Resp foreign = api.send("GET", "/sponsor/orders/" + no, null, "Authorization", "Bearer " + other.accessToken());
        Resp unknown = api.send("GET", "/sponsor/orders/DW000000000000ZZZZZZ", null,
                "Authorization", "Bearer " + other.accessToken());
        assertThat(foreign.status()).isEqualTo(404);
        assertThat(foreign.body()).isEqualTo(unknown.body());
        assertThat(api.send("GET", "/sponsor/orders/" + no, null).status()).isEqualTo(401);
    }

    @Test
    void queryCompensationCreditsAPaidOrderWhoseNotificationNeverArrived() {
        Member m = signUp();
        JsonNode order = createOk(m, "TWD_10");
        String no = order.path("orderNo").asText();
        Map<String, String> q = new LinkedHashMap<>();
        q.put("MerchantID", MERCHANT);
        q.put("MerchantTradeNo", no);
        q.put("TradeNo", "2612151225000002");
        q.put("TradeAmt", "10");
        q.put("TradeStatus", "1");
        q.put("PaymentType", "TWQR_OPAY");
        q.put("SimulatePaid", "0");
        q.put("CustomField1", m.id());
        q.put("CheckMacValue", EcpayCheckMac.compute(q, HASH_KEY, HASH_IV));
        gateway.scripted.put(no, q);
        int before = gateway.calls.get();

        // Younger than 10 minutes: ECPay is not asked.
        String auth = "Bearer " + m.accessToken();
        assertThat(api.send("GET", "/sponsor/orders/" + no, null, "Authorization", auth).body().path("data")
                .path("status").asText()).isEqualTo("CREATED");
        assertThat(gateway.calls.get()).isEqualTo(before);

        clock.advance(Duration.ofMinutes(11));
        JsonNode d = api.send("GET", "/sponsor/orders/" + no, null, "Authorization", auth).body().path("data");
        assertThat(d.path("status").asText()).isEqualTo("PAID");
        assertThat(d.path("sponsorTier").asInt()).isEqualTo(1);
        assertThat(gateway.calls.get()).isEqualTo(before + 1);
        // A late ReturnURL does not credit again.
        assertThat(notifyReturn(paidForm(order, m.id(), Map.of())).body()).isEqualTo("1|OK");
        assertThat(total(m.id())).isEqualTo(10);
        // Paid orders are never queried again.
        clock.advance(Duration.ofMinutes(11));
        api.send("GET", "/sponsor/orders/" + no, null, "Authorization", auth);
        assertThat(gateway.calls.get()).isEqualTo(before + 1);
        clock.advance(Duration.ofMinutes(-22));
    }
}
