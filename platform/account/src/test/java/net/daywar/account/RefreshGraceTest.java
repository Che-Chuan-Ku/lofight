package net.daywar.account;

import static net.daywar.account.TestSupport.freshEmail;
import static net.daywar.account.TestSupport.freshIp;
import static net.daywar.account.TestSupport.googleToken;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import net.daywar.account.TestSupport.Api;
import net.daywar.account.TestSupport.Resp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

/** Refresh-token grace window (default 30 s), driven by a controllable clock instead of sleeping. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({TestSupport.GoogleStubConfig.class, RefreshGraceTest.ClockConfig.class})
class RefreshGraceTest {

    private static final String PASSWORD = "correct-horse-8";

    /** Mutable clock; only moves forward, so it stays consistent with rows written by other test classes. */
    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.now());

        void advance(Duration d) {
            now.updateAndGet(i -> i.plus(d));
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
            return now.get();
        }
    }

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    MutableClock clock;

    Api api;

    @BeforeEach
    void setUp() {
        api = new Api(port);
    }

    private Resp registerOk() {
        Resp r = api.register(freshEmail(), PASSWORD, freshIp());
        assertThat(r.status()).isEqualTo(201);
        return r;
    }

    @Test
    void reuseInsideGraceSucceedsAndKeepsIssuedTokensValid() {
        String first = registerOk().refreshCookie();
        String second = api.refresh(first).refreshCookie();
        clock.advance(Duration.ofSeconds(10));

        Resp again = api.refresh(first);
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.accessToken()).isNotBlank();
        String sibling = again.refreshCookie();
        assertThat(sibling).isNotBlank().isNotEqualTo(first).isNotEqualTo(second);

        // The successor handed out earlier and the sibling both still rotate.
        assertThat(api.refresh(second).status()).isEqualTo(200);
        assertThat(api.refresh(sibling).status()).isEqualTo(200);
    }

    @Test
    void reuseAfterGraceIsAReplayAndRevokesEverything() {
        String email = freshEmail();
        Resp reg = api.register(email, PASSWORD, freshIp());
        String first = reg.refreshCookie();
        String otherDevice = api.login(email, PASSWORD, freshIp()).refreshCookie();
        String second = api.refresh(first).refreshCookie();
        clock.advance(Duration.ofSeconds(31));

        Resp replay = api.refresh(first);
        assertThat(replay.status()).isEqualTo(401);
        assertThat(replay.code()).isEqualTo("act010");
        assertThat(api.refresh(second).status()).isEqualTo(401);
        assertThat(api.refresh(otherDevice).status()).isEqualTo(401);
    }

    @Test
    void logoutDisablesTheGraceWindow() {
        String first = registerOk().refreshCookie();
        String second = api.refresh(first).refreshCookie();
        assertThat(api.logout(second).status()).isEqualTo(204);
        assertThat(api.refresh(first).status()).isEqualTo(401);
        assertThat(api.refresh(second).status()).isEqualTo(401);
    }

    @Test
    void googleTakeoverDisablesTheGraceWindow() {
        String email = freshEmail();
        String first = api.register(email, PASSWORD, freshIp()).refreshCookie();
        api.refresh(first);
        Resp g = api.google(googleToken("sub-grace-" + System.nanoTime(), email, true), freshIp());
        assertThat(g.status()).isEqualTo(200);
        assertThat(api.refresh(first).status()).isEqualTo(401);
        assertThat(api.refresh(g.refreshCookie()).status()).isEqualTo(200);
    }

    @Test
    void siblingsPerRotatedTokenAreCappedWithoutRevoking() {
        String first = registerOk().refreshCookie();
        String second = api.refresh(first).refreshCookie();
        for (int i = 0; i < 10; i++) {
            assertThat(api.refresh(first).status()).isEqualTo(200);
        }
        // Over the cap: refused, but nothing is revoked.
        assertThat(api.refresh(first).status()).isEqualTo(401);
        assertThat(api.refresh(second).status()).isEqualTo(200);
    }

    @Test
    void parallelRefreshesWithTheSameTokenBothSucceed() throws Exception {
        String first = registerOk().refreshCookie();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Resp> call = () -> {
                go.await();
                return api.refresh(first);
            };
            Future<Resp> a = pool.submit(call);
            Future<Resp> b = pool.submit(call);
            go.countDown();
            List<Resp> both = List.of(a.get(), b.get());
            assertThat(both).extracting(Resp::status).containsExactly(200, 200);
            String c1 = both.get(0).refreshCookie();
            String c2 = both.get(1).refreshCookie();
            assertThat(c1).isNotEqualTo(c2);
            assertThat(api.refresh(c1).status()).isEqualTo(200);
            assertThat(api.refresh(c2).status()).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }
}
