package net.daywar.account;

import static net.daywar.account.TestSupport.freshEmail;
import static net.daywar.account.TestSupport.freshIp;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import net.daywar.account.TestSupport.Api;
import net.daywar.account.TestSupport.Resp;
import net.daywar.account.sponsor.EcpayCheckMac;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * ecpay.env=prod with a (fake) real merchant: a back-office simulated payment (SimulatePaid=1) is never credited, and
 * the checkout points at the production cashier. The public test merchant itself is refused at startup in prod
 * (EcpayPropertiesTest.prodRejectsPublicTestMerchant / prodWithTestMerchantAlwaysFailsEvenWithAllowFlag).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ecpay.env=prod", "ecpay.allow-test-merchant=false", "ecpay.merchant-id=1234567",
        "ecpay.hash-key=prodTestKey00001", "ecpay.hash-iv=prodTestIv000001"})
@ActiveProfiles("test")
@Import(TestSupport.GoogleStubConfig.class)
class SponsorProdModeTest {

    private static final String KEY = "prodTestKey00001";
    private static final String IV = "prodTestIv000001";

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void simulatedPaymentIsNotCreditedInProd() {
        Api api = new Api(port);
        Resp reg = api.register(freshEmail(), "correct-horse-8", freshIp());
        String id = reg.body().path("data").path("account").path("id").asText();
        Resp created = api.send("POST", "/sponsor/orders", Map.of("planId", "TWD_10"), "Authorization",
                "Bearer " + reg.accessToken());
        assertThat(created.status()).isEqualTo(201);
        JsonNode d = created.body().path("data");
        assertThat(d.path("checkout").path("action").asText())
                .isEqualTo("https://payment.ecpay.com.tw/Cashier/AioCheckOut/V5");
        String no = d.path("orderNo").asText();

        Map<String, String> f = new LinkedHashMap<>();
        f.put("CustomField1", id);
        f.put("MerchantID", "1234567");
        f.put("MerchantTradeNo", no);
        f.put("PaymentType", "TWQR_OPAY");
        f.put("RtnCode", "1");
        f.put("RtnMsg", "交易成功");
        f.put("SimulatePaid", "1");
        f.put("TradeAmt", "10");
        f.put("TradeNo", "2612151225000003");
        f.put("CheckMacValue", EcpayCheckMac.compute(f, KEY, IV));
        assertThat(api.postForm("/payments/ecpay/return", f).body()).isEqualTo("1|OK");

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT payment_status, failure_reason, is_simulated FROM sponsor_orders WHERE merchant_trade_no = ?", no);
        assertThat(row.get("payment_status")).isEqualTo("FAILED");
        assertThat(row.get("failure_reason")).isEqualTo("SIMULATED_IN_PROD");
        assertThat(row.get("is_simulated")).isEqualTo(true);
        assertThat(jdbc.queryForObject("SELECT sponsored_total_twd FROM accounts WHERE id = ?::uuid", Integer.class, id))
                .isZero();
    }
}
