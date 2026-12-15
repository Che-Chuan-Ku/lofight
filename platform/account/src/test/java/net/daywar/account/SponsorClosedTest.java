package net.daywar.account;

import static net.daywar.account.TestSupport.freshEmail;
import static net.daywar.account.TestSupport.freshIp;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import net.daywar.account.TestSupport.Api;
import net.daywar.account.TestSupport.Resp;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** ECPAY_MERCHANT_ID empty: sponsorship is closed, the status says so and order creation answers act020. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ecpay.merchant-id=", "ecpay.hash-key=", "ecpay.hash-iv=", "ecpay.allow-test-merchant=false"})
@ActiveProfiles("test")
@Import(TestSupport.GoogleStubConfig.class)
class SponsorClosedTest {

    @LocalServerPort
    int port;

    @Test
    void closedSponsorshipListsNoPlansAndRefusesOrders() {
        Api api = new Api(port);
        Resp status = api.send("GET", "/sponsor", null);
        assertThat(status.status()).isEqualTo(200);
        assertThat(status.body().path("data").path("enabled").asBoolean()).isFalse();
        assertThat(status.body().path("data").path("plans")).isEmpty();

        Resp reg = api.register(freshEmail(), "correct-horse-8", freshIp());
        Resp created = api.send("POST", "/sponsor/orders", Map.of("planId", "TWD_10"), "Authorization",
                "Bearer " + reg.accessToken());
        assertThat(created.status()).isEqualTo(403);
        assertThat(created.code()).isEqualTo("act020");
        assertThat(created.body().path("message").asText()).isEqualTo("贊助尚未開放");
    }
}
