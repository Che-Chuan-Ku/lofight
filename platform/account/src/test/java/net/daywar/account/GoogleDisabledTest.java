package net.daywar.account;

import static org.assertj.core.api.Assertions.assertThat;

import net.daywar.account.TestSupport.Api;
import net.daywar.account.TestSupport.Resp;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** GOOGLE_CLIENT_ID unset: the Google endpoint answers a distinct error instead of trying. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "account.google.client-id=")
@ActiveProfiles("test")
@Import(TestSupport.GoogleStubConfig.class)
class GoogleDisabledTest {

    @LocalServerPort
    int port;

    @Test
    void googleSignInIsUnavailable() {
        Resp r = new Api(port).google(TestSupport.googleToken("sub-x", TestSupport.freshEmail(), true), TestSupport.freshIp());
        assertThat(r.status()).isEqualTo(503);
        assertThat(r.code()).isEqualTo("act008");
    }
}
