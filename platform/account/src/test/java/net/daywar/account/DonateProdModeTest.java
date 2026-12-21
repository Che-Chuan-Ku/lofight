package net.daywar.account;

import static net.daywar.account.TestSupport.freshEmail;
import static net.daywar.account.TestSupport.freshIp;
import static org.assertj.core.api.Assertions.assertThat;

import net.daywar.account.TestSupport.Api;
import net.daywar.account.TestSupport.Resp;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** DONATE mode with ecpay.env=prod and a (fake) real merchant: a back-office simulated payment is never credited. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ecpay.env=prod", "ecpay.allow-test-merchant=false", "ecpay.merchant-id=1234567",
        "ecpay.hash-key=prodTestKey00001", "ecpay.hash-iv=prodTestIv000001",
        "ecpay.donate-url=https://p.ecpay.com.tw/43C219A"})
@ActiveProfiles("test")
@Import(TestSupport.GoogleStubConfig.class)
class DonateProdModeTest {

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void simulatedDonationIsStoredButNotCreditedInProd() {
        Api api = new Api(port);
        Resp reg = api.register(freshEmail(), "correct-horse-8", freshIp());
        String id = reg.body().path("data").path("account").path("id").asText();
        String name = "Prod" + Long.toString(System.nanoTime() % 100_000_000L, 36);
        assertThat(api.patchNickname(reg.accessToken(), name).status()).isEqualTo(200);

        String tradeNo = "P" + System.nanoTime() % 1_000_000_000_000L;
        DonateNotices.Spec s = new DonateNotices.Spec("1234567", "prodTestKey00001", "prodTestIv000001")
                .trade(tradeNo).patron(name).amount(200).simulated();
        assertThat(DonateNotices.post(port, s.build())).isEqualTo("1|OK");
        assertThat(jdbc.queryForObject("SELECT match_status FROM donations WHERE trade_no = ?", String.class, tradeNo))
                .isEqualTo("SIMULATED");
        assertThat(jdbc.queryForObject("SELECT sponsored_total_twd FROM accounts WHERE id = ?::uuid", Integer.class, id))
                .isZero();

        // The same account is credited by a real (non-simulated) payment.
        DonateNotices.Spec real = new DonateNotices.Spec("1234567", "prodTestKey00001", "prodTestIv000001")
                .trade(tradeNo + "R").patron(name).amount(20);
        assertThat(DonateNotices.post(port, real.build())).isEqualTo("1|OK");
        assertThat(jdbc.queryForObject("SELECT sponsored_total_twd FROM accounts WHERE id = ?::uuid", Integer.class, id))
                .isEqualTo(20);
    }
}
