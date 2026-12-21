package net.daywar.account;

import static net.daywar.account.TestSupport.freshEmail;
import static net.daywar.account.TestSupport.freshIp;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jwt.SignedJWT;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import net.daywar.account.DonateNotices.Spec;
import net.daywar.account.TestSupport.Api;
import net.daywar.account.TestSupport.Resp;
import net.daywar.account.service.AbuseGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * DONATE mode (ECPAY_DONATE_URL set) end to end over real HTTP and PostgreSQL, stage with the public test merchant.
 * ECPay is played by the test: notifications are encrypted and signed with the public stage key.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "ecpay.donate-url=https://p.ecpay.com.tw/43C219A")
@ActiveProfiles("test")
@Import(TestSupport.GoogleStubConfig.class)
class DonateApiTest {

    static final String MERCHANT = "3002607";
    static final String HASH_KEY = "pwFHCqoQZGmho4w6";
    static final String HASH_IV = "EkRm7iFT261dpevs";
    private static final AtomicLong TRADE = new AtomicLong(System.nanoTime() % 1_000_000_000_000L);

    @LocalServerPort
    int port;

    @Autowired
    AbuseGuard guard;

    @Autowired
    JdbcTemplate jdbc;

    Api api;

    @BeforeEach
    void setUp() {
        api = new Api(port);
        guard.reset();
    }

    record Member(String accessToken, String refreshCookie, String id, String nickname) {
    }

    private Member signUp() {
        Resp r = api.register(freshEmail(), "correct-horse-8", freshIp());
        assertThat(r.status()).isEqualTo(201);
        JsonNode a = r.body().path("data").path("account");
        return new Member(r.accessToken(), r.refreshCookie(), a.path("id").asText(), a.path("nickname").asText());
    }

    private Member signUpNamed(String nickname) {
        Member m = signUp();
        Resp r = api.patchNickname(m.accessToken(), nickname);
        assertThat(r.status()).as(String.valueOf(r.body())).isEqualTo(200);
        return new Member(r.accessToken(), m.refreshCookie(), m.id(), nickname);
    }

    /** A nickname nobody else in the shared test database has (ASCII, mixed case, 10 characters). */
    private static String uniqueName() {
        StringBuilder b = new StringBuilder("Dn");
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 8; i++) {
            b.append((char) ((r.nextBoolean() ? 'a' : 'A') + r.nextInt(26)));
        }
        return b.toString();
    }

    private static String tradeNo() {
        return "T" + TRADE.incrementAndGet();
    }

    private static Spec spec() {
        return new Spec(MERCHANT, HASH_KEY, HASH_IV).trade(tradeNo());
    }

    private String post(Spec s) {
        return DonateNotices.post(port, s.build());
    }

    private int total(String accountId) {
        return jdbc.queryForObject("SELECT sponsored_total_twd FROM accounts WHERE id = ?::uuid", Integer.class, accountId);
    }

    private Map<String, Object> row(String tradeNo) {
        return jdbc.queryForMap("SELECT match_status, account_id::text AS account_id, amount_twd, patron_name, "
                + "credit_source, credited_at, payload FROM donations WHERE trade_no = ?", tradeNo);
    }

    private int rows(String tradeNo) {
        return jdbc.queryForObject("SELECT count(*) FROM donations WHERE trade_no = ?", Integer.class, tradeNo);
    }

    private static Object claim(String token, String name) throws Exception {
        return SignedJWT.parse(token).getJWTClaimsSet().getClaim(name);
    }

    // ---- Mode ----------------------------------------------------------------------------------------------------

    @Test
    void statusReportsDonateModeWithTheLinkAndNoPlans() {
        JsonNode d = api.send("GET", "/sponsor", null).body().path("data");
        assertThat(d.path("enabled").asBoolean()).isTrue();
        assertThat(d.path("mode").asText()).isEqualTo("DONATE");
        assertThat(d.path("donateUrl").asText()).isEqualTo("https://p.ecpay.com.tw/43C219A");
        assertThat(d.path("plans").size()).isZero();
        assertThat(d.path("me").isNull()).isTrue();
    }

    @Test
    void aioOrderCreationIsRefusedInDonateMode() {
        Member m = signUp();
        Resp r = api.send("POST", "/sponsor/orders", Map.of("planId", "TWD_10"), "Authorization", "Bearer " + m.accessToken());
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("act023");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sponsor_orders WHERE account_id = ?::uuid", Integer.class,
                m.id())).isZero();
    }

    // ---- Matching and crediting -----------------------------------------------------------------------------------

    @Test
    void uniqueNicknameIsCreditedAndTheNextTokenCarriesTheTier() throws Exception {
        String name = uniqueName();
        Member m = signUpNamed(name);
        Spec first = spec().patron(name).amount(50);
        assertThat(post(first)).isEqualTo("1|OK");
        Map<String, Object> r = row(first.tradeNo);
        assertThat(r.get("match_status")).isEqualTo("MATCHED");
        assertThat(r.get("account_id")).isEqualTo(m.id());
        assertThat(r.get("credit_source")).isEqualTo("AUTO");
        assertThat(r.get("credited_at")).isNotNull();
        assertThat((String) r.get("payload")).doesNotContain("CheckMacValue");
        assertThat(total(m.id())).isEqualTo(50);
        assertThat(jdbc.queryForObject("SELECT first_sponsored_at IS NOT NULL FROM accounts WHERE id = ?::uuid",
                Boolean.class, m.id())).isTrue();

        Resp refreshed = api.refresh(m.refreshCookie());
        assertThat(refreshed.status()).isEqualTo(200);
        assertThat(claim(refreshed.accessToken(), "sponsorTier")).isEqualTo(1L);
        JsonNode me = api.send("GET", "/sponsor", null, "Authorization", "Bearer " + refreshed.accessToken())
                .body().path("data").path("me");
        assertThat(me.path("totalTwd").asInt()).isEqualTo(50);
        assertThat(me.path("sponsorTier").asInt()).isEqualTo(1);

        // A second donation (JSON body this time) lifts the cumulative total over the tier-2 threshold.
        assertThat(post(spec().patron(name).amount(150).json())).isEqualTo("1|OK");
        assertThat(total(m.id())).isEqualTo(200);
        Resp again = api.refresh(refreshed.refreshCookie());
        assertThat(claim(again.accessToken(), "sponsorTier")).isEqualTo(2L);
        assertThat(api.me(again.accessToken()).body().path("data").path("sponsorTier").asInt()).isEqualTo(2);
    }

    @Test
    void duplicateTradeNoIsCreditedOnce() throws Exception {
        String name = uniqueName();
        Member m = signUpNamed(name);
        Spec s = spec().patron(name).amount(30);
        DonateNotices.Notice notice = s.build();
        assertThat(DonateNotices.post(port, notice)).isEqualTo("1|OK");
        assertThat(DonateNotices.post(port, notice)).isEqualTo("1|OK");
        // Concurrent resends: the unique trade_no lets exactly one through.
        Spec c = spec().patron(name).amount(20);
        DonateNotices.Notice concurrent = c.build();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<String>> answers = pool.invokeAll(List.<Callable<String>>of(
                    () -> DonateNotices.post(port, concurrent), () -> DonateNotices.post(port, concurrent),
                    () -> DonateNotices.post(port, concurrent), () -> DonateNotices.post(port, concurrent)));
            for (Future<String> a : answers) {
                assertThat(a.get()).isEqualTo("1|OK");
            }
        } finally {
            pool.shutdown();
        }
        assertThat(rows(s.tradeNo)).isEqualTo(1);
        assertThat(rows(c.tradeNo)).isEqualTo(1);
        assertThat(total(m.id())).isEqualTo(50);
    }

    @Test
    void unknownNameIsStoredUnmatchedWithNameAndAmountAndNothingIsCredited() {
        Member bystander = signUpNamed(uniqueName());
        String nobody = uniqueName();
        Spec s = spec().patron(nobody).amount(77);
        assertThat(post(s)).isEqualTo("1|OK");
        Map<String, Object> r = row(s.tradeNo);
        assertThat(r.get("match_status")).isEqualTo("UNMATCHED");
        assertThat(r.get("account_id")).isNull();
        assertThat(r.get("credited_at")).isNull();
        assertThat(r.get("patron_name")).isEqualTo(nobody);
        assertThat(r.get("amount_twd")).isEqualTo(77);
        assertThat(total(bystander.id())).isZero();

        Spec empty = spec().patron("   ");
        assertThat(post(empty)).isEqualTo("1|OK");
        assertThat(row(empty.tradeNo).get("match_status")).isEqualTo("UNMATCHED");
    }

    @Test
    void twoAccountsWithTheSameNicknameAreAmbiguous() {
        String name = uniqueName();
        Member a = signUpNamed(name);
        Member b = signUpNamed(name.toLowerCase());
        Spec s = spec().patron(name).amount(40);
        assertThat(post(s)).isEqualTo("1|OK");
        assertThat(row(s.tradeNo).get("match_status")).isEqualTo("AMBIGUOUS");
        assertThat(row(s.tradeNo).get("account_id")).isNull();
        assertThat(total(a.id())).isZero();
        assertThat(total(b.id())).isZero();
    }

    @Test
    void systemDefaultNameIsNeverCredited() {
        Member m = signUp();
        assertThat(m.nickname()).matches("^勇者[0-9]{3}$");
        Spec s = spec().patron(m.nickname()).amount(60);
        assertThat(post(s)).isEqualTo("1|OK");
        assertThat(row(s.tradeNo).get("match_status")).isEqualTo("DEFAULT_NAME");
        assertThat(total(m.id())).isZero();
        // Full-width digits are the same default name.
        Spec wide = spec().patron("勇者１２３");
        assertThat(post(wide)).isEqualTo("1|OK");
        assertThat(row(wide.tradeNo).get("match_status")).isEqualTo("DEFAULT_NAME");
    }

    @Test
    void matchIgnoresCaseWidthAndOuterSpaces() {
        String name = uniqueName();
        Member m = signUpNamed(name);
        StringBuilder wide = new StringBuilder("  ");
        for (char ch : name.toUpperCase().toCharArray()) {
            wide.append((char) (ch - 'A' + 'Ａ'));
        }
        Spec s = spec().patron(wide.append(' ').toString()).amount(10);
        assertThat(post(s)).isEqualTo("1|OK");
        assertThat(row(s.tradeNo).get("match_status")).isEqualTo("MATCHED");
        assertThat(total(m.id())).isEqualTo(10);
    }

    @Test
    void disabledAccountsDoNotCount() {
        String name = uniqueName();
        Member active = signUpNamed(name);
        Member disabled = signUpNamed(name);
        jdbc.update("UPDATE accounts SET status = 'disabled' WHERE id = ?::uuid", disabled.id());
        Spec s = spec().patron(name).amount(15);
        assertThat(post(s)).isEqualTo("1|OK");
        assertThat(row(s.tradeNo).get("match_status")).isEqualTo("MATCHED");
        assertThat(total(active.id())).isEqualTo(15);
        assertThat(total(disabled.id())).isZero();
    }

    // ---- Verification ---------------------------------------------------------------------------------------------

    @Test
    void badSignatureOrWrongMerchantIsRejectedAndNothingIsStoredOrCredited() {
        String name = uniqueName();
        Member m = signUpNamed(name);
        Spec badMac = spec().patron(name).badMac();
        assertThat(post(badMac)).isEqualTo("0|CheckMacValueError");
        assertThat(rows(badMac.tradeNo)).isZero();

        Spec wrongKey = new Spec(MERCHANT, "0123456789abcdef", "fedcba9876543210").trade(tradeNo()).patron(name);
        assertThat(post(wrongKey)).isEqualTo("0|CheckMacValueError");
        assertThat(rows(wrongKey.tradeNo)).isZero();

        Spec outer = spec().patron(name).outerMerchant("9999999");
        assertThat(post(outer)).isEqualTo("0|MerchantIdError");
        assertThat(rows(outer.tradeNo)).isZero();

        // Verified but the inner merchant differs: answered 1|OK (stop resends), kept as INVALID, never credited.
        Spec inner = spec().patron(name).innerMerchant("9999999");
        assertThat(post(inner)).isEqualTo("1|OK");
        assertThat(row(inner.tradeNo).get("match_status")).isEqualTo("INVALID");
        assertThat(total(m.id())).isZero();
    }

    @Test
    void ciphertextSignatureVariantIsAccepted() {
        String name = uniqueName();
        Member m = signUpNamed(name);
        assertThat(post(spec().patron(name).amount(25).signCiphertext())).isEqualTo("1|OK");
        assertThat(total(m.id())).isEqualTo(25);
    }

    @Test
    void unpaidNotificationsAreNotStoredSoALaterPaymentStillCounts() {
        String name = uniqueName();
        Member m = signUpNamed(name);
        String no = tradeNo();
        assertThat(post(spec().trade(no).patron(name).rtnCode(0))).isEqualTo("1|OK");
        assertThat(post(spec().trade(no).patron(name).tradeStatus(0))).isEqualTo("1|OK");
        assertThat(rows(no)).isZero();
        assertThat(post(spec().trade(no).patron(name).amount(12))).isEqualTo("1|OK");
        assertThat(total(m.id())).isEqualTo(12);
    }

    @Test
    void unusableFieldsAreKeptAsInvalid() {
        Spec zero = spec().patron(uniqueName()).amount(0);
        assertThat(post(zero)).isEqualTo("1|OK");
        assertThat(row(zero.tradeNo).get("match_status")).isEqualTo("INVALID");
        Spec notJson = spec().plaintext("this is not json");
        assertThat(post(notJson)).isEqualTo("1|OK");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM donations WHERE match_status = 'INVALID' AND payload = ?",
                Integer.class, "this is not json")).isPositive();
    }

    @Test
    void emptyOrMissingDataIsABadRequest() {
        assertThat(DonateNotices.post(port, new DonateNotices.Notice(false, MERCHANT, " ", "x")))
                .isEqualTo("0|BadRequest");
    }

    @Test
    void simulatedPaymentIsHonouredOnStageWithTheTestMerchantOptIn() {
        String name = uniqueName();
        Member m = signUpNamed(name);
        Spec s = spec().patron(name).amount(10).simulated();
        assertThat(post(s)).isEqualTo("1|OK");
        assertThat(row(s.tradeNo).get("match_status")).isEqualTo("MATCHED");
        assertThat(total(m.id())).isEqualTo(10);
    }
}
