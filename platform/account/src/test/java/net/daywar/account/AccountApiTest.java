package net.daywar.account;

import static net.daywar.account.TestSupport.freshEmail;
import static net.daywar.account.TestSupport.freshIp;
import static net.daywar.account.TestSupport.googleToken;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.SignedJWT;
import java.util.List;
import java.util.Map;
import net.daywar.account.TestSupport.Api;
import net.daywar.account.TestSupport.Resp;
import net.daywar.account.service.AbuseGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * End-to-end tests over real HTTP against PostgreSQL (Testcontainers); Google is the only test double. The refresh
 * grace window is off here so replay detection is immediate; RefreshGraceTest covers the grace behaviour.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "account.refresh-token-grace=0s")
@ActiveProfiles("test")
@Import(TestSupport.GoogleStubConfig.class)
class AccountApiTest {

    private static final String PASSWORD = "correct-horse-8";

    @LocalServerPort
    int port;

    @Autowired
    AbuseGuard guard;

    Api api;

    @BeforeEach
    void setUp() {
        api = new Api(port);
        guard.reset();
    }

    private Resp registerOk(String email) {
        Resp r = api.register(email, PASSWORD, freshIp());
        assertThat(r.status()).isEqualTo(201);
        return r;
    }

    // ---- Registration ---------------------------------------------------------------------------------------

    @Test
    void registerCreatesAccountWithDefaultNicknameAndSession() {
        Resp r = api.register("  New.Player" + System.nanoTime() + "@Example.COM ", PASSWORD, freshIp());
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().path("status").asText()).isEqualTo("success");
        assertThat(r.code()).isEqualTo("201000");
        JsonNode account = r.body().path("data").path("account");
        assertThat(account.path("nickname").asText()).matches("^勇者\\d{3}$");
        assertThat(account.path("loginMethods")).hasSize(1);
        assertThat(account.path("loginMethods").get(0).asText()).isEqualTo("password");
        assertThat(r.body().toString()).doesNotContain("@").doesNotContainIgnoringCase("email");
        assertThat(r.body().path("data").path("expiresIn").asLong()).isEqualTo(900);
        assertThat(r.headers().get("cache-control")).anyMatch(v -> v.contains("no-store"));

        String cookie = r.refreshCookieHeader();
        assertThat(cookie).contains("HttpOnly").contains("Secure").contains("SameSite=Strict")
                .contains("Path=/api/acct/v1/session").contains("Max-Age=2592000");
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() {
        String email = freshEmail();
        registerOk(email);
        Resp again = api.register(email.toUpperCase(), "another-password", freshIp());
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.code()).isEqualTo("act004");
    }

    @Test
    void invalidEmailIsRejected() {
        for (String bad : List.of("", "no-at-sign", "a@b", "two@@example.com", "sp ace@example.com")) {
            Resp r = api.register(bad, PASSWORD, freshIp());
            assertThat(r.status()).as(bad).isEqualTo(400);
            assertThat(r.code()).as(bad).isEqualTo("act001");
        }
    }

    @Test
    void passwordLengthBoundaries() {
        assertThat(api.register(freshEmail(), "a".repeat(7), freshIp()).status()).isEqualTo(400);
        assertThat(api.register(freshEmail(), "a".repeat(7), freshIp()).code()).isEqualTo("act002");
        assertThat(api.register(freshEmail(), "a".repeat(8), freshIp()).status()).isEqualTo(201);
        String email72 = freshEmail();
        assertThat(api.register(email72, "b".repeat(72), freshIp()).status()).isEqualTo(201);
        assertThat(api.login(email72, "b".repeat(72), freshIp()).status()).isEqualTo(200);
        assertThat(api.register(freshEmail(), "a".repeat(73), freshIp()).status()).isEqualTo(400);
        assertThat(api.register(freshEmail(), "a".repeat(73), freshIp()).code()).isEqualTo("act002");
    }

    @Test
    void missingBodyFieldsAreRejected() {
        assertThat(api.send("POST", "/accounts", "{}", "X-Forwarded-For", freshIp()).status()).isEqualTo(400);
        assertThat(api.send("POST", "/accounts", "not json", "X-Forwarded-For", freshIp()).code()).isEqualTo("act000");
    }

    // ---- Password sign-in ------------------------------------------------------------------------------------

    @Test
    void passwordLoginSucceedsAndFailuresLookTheSame() {
        String email = freshEmail();
        registerOk(email);
        Resp ok = api.login(email.toUpperCase(), PASSWORD, freshIp());
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.accessToken()).isNotBlank();
        assertThat(ok.refreshCookie()).isNotBlank();

        Resp wrongPassword = api.login(email, "wrong-password", freshIp());
        Resp unknownEmail = api.login(freshEmail(), PASSWORD, freshIp());
        assertThat(wrongPassword.status()).isEqualTo(401);
        assertThat(unknownEmail.status()).isEqualTo(401);
        assertThat(wrongPassword.body()).isEqualTo(unknownEmail.body());
        assertThat(wrongPassword.code()).isEqualTo("act005");
        assertThat(wrongPassword.refreshCookie()).isNull();
    }

    @Test
    void tenConsecutiveFailuresLockTheEmail() {
        String email = freshEmail();
        registerOk(email);
        for (int i = 0; i < 10; i++) {
            // A new address per attempt: the lock is per email, independent of the per-IP limit.
            assertThat(api.login(email, "wrong-password-" + i, freshIp()).status()).isEqualTo(401);
        }
        Resp locked = api.login(email, PASSWORD, freshIp());
        assertThat(locked.status()).isEqualTo(423);
        assertThat(locked.code()).isEqualTo("act006");
        assertThat(locked.headers()).containsKey("retry-after");

        // Unknown emails lock the same way, so a lock says nothing about whether the account exists.
        String unknown = freshEmail();
        for (int i = 0; i < 10; i++) {
            api.login(unknown, "wrong-password", freshIp());
        }
        assertThat(api.login(unknown, "wrong-password", freshIp()).status()).isEqualTo(423);
    }

    @Test
    void successResetsTheFailureStreak() {
        String email = freshEmail();
        registerOk(email);
        for (int i = 0; i < 9; i++) {
            api.login(email, "wrong-password", freshIp());
        }
        assertThat(api.login(email, PASSWORD, freshIp()).status()).isEqualTo(200);
        for (int i = 0; i < 9; i++) {
            api.login(email, "wrong-password", freshIp());
        }
        assertThat(api.login(email, PASSWORD, freshIp()).status()).isEqualTo(200);
    }

    @Test
    void registrationIsLimitedPerIp() {
        String ip = freshIp();
        for (int i = 0; i < 5; i++) {
            assertThat(api.register(freshEmail(), PASSWORD, ip).status()).isEqualTo(201);
        }
        Resp limited = api.register(freshEmail(), PASSWORD, ip);
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.code()).isEqualTo("act007");
        assertThat(api.register(freshEmail(), PASSWORD, freshIp()).status()).isEqualTo(201);
    }

    @Test
    void loginIsLimitedPerIp() {
        String email = freshEmail();
        registerOk(email);
        String ip = freshIp();
        for (int i = 0; i < 10; i++) {
            assertThat(api.login(email, PASSWORD, ip).status()).isEqualTo(200);
        }
        assertThat(api.login(email, PASSWORD, ip).status()).isEqualTo(429);
        assertThat(api.google(googleToken("sub-limit", freshEmail(), true), ip).status()).isEqualTo(429);
    }

    @Test
    void spoofedForwardedEntriesDoNotEscapeTheLimit() {
        String email = freshEmail();
        registerOk(email);
        String realIp = freshIp();
        for (int i = 0; i < 10; i++) {
            // The client prepends a fake address; the proxy-written right-most entry is what counts.
            assertThat(api.login(email, PASSWORD, "198.51.100." + i + ", " + realIp).status()).isEqualTo(200);
        }
        assertThat(api.login(email, PASSWORD, "198.51.100.99, " + realIp).status()).isEqualTo(429);
    }

    // ---- Refresh / logout ------------------------------------------------------------------------------------

    @Test
    void refreshRotatesTheToken() {
        Resp reg = registerOk(freshEmail());
        String first = reg.refreshCookie();
        Resp r1 = api.refresh(first);
        assertThat(r1.status()).isEqualTo(200);
        String second = r1.refreshCookie();
        assertThat(second).isNotBlank().isNotEqualTo(first);
        assertThat(r1.accessToken()).isNotBlank();
        assertThat(r1.body().path("data").path("account").path("id").asText())
                .isEqualTo(reg.body().path("data").path("account").path("id").asText());
        Resp r2 = api.refresh(second);
        assertThat(r2.status()).isEqualTo(200);
        assertThat(r2.refreshCookie()).isNotEqualTo(second);
    }

    @Test
    void replayOfARotatedTokenRevokesTheWholeFamily() {
        Resp reg = registerOk(freshEmail());
        String first = reg.refreshCookie();
        String second = api.refresh(first).refreshCookie();

        Resp replay = api.refresh(first);
        assertThat(replay.status()).isEqualTo(401);
        assertThat(replay.code()).isEqualTo("act010");
        assertThat(replay.refreshCookieHeader()).contains("Max-Age=0");
        // The legitimate holder's newer token is gone too.
        assertThat(api.refresh(second).status()).isEqualTo(401);
    }

    @Test
    void replayRevokesOtherSessionsOfTheAccount() {
        String email = freshEmail();
        Resp reg = registerOk(email);
        String otherDevice = api.login(email, PASSWORD, freshIp()).refreshCookie();
        String first = reg.refreshCookie();
        api.refresh(first);
        assertThat(api.refresh(first).status()).isEqualTo(401);
        assertThat(api.refresh(otherDevice).status()).isEqualTo(401);
    }

    @Test
    void logoutRevokesAndClearsTheCookie() {
        Resp reg = registerOk(freshEmail());
        String cookie = reg.refreshCookie();
        Resp out = api.logout(cookie);
        assertThat(out.status()).isEqualTo(204);
        assertThat(out.refreshCookieHeader()).contains("Max-Age=0").contains("Path=/api/acct/v1/session");
        assertThat(api.refresh(cookie).status()).isEqualTo(401);
        // Logging out without a cookie is harmless.
        assertThat(api.logout(null).status()).isEqualTo(204);
    }

    @Test
    void refreshWithoutCookieOrWithGarbageFails() {
        assertThat(api.refresh(null).status()).isEqualTo(401);
        assertThat(api.refresh("not-a-real-token").status()).isEqualTo(401);
    }

    @Test
    void cookieEndpointsRequireAllowedOriginAndCustomHeader() {
        String cookie = registerOk(freshEmail()).refreshCookie();
        String c = "dw_rt=" + cookie;
        Resp noOrigin = api.send("POST", "/session/refresh", null, "X-DW-Auth", "1", "Cookie", c);
        Resp badOrigin = api.send("POST", "/session/refresh", null, "Origin", "https://evil.example", "X-DW-Auth", "1", "Cookie", c);
        Resp noHeader = api.send("POST", "/session/refresh", null, "Origin", TestSupport.ORIGIN, "Cookie", c);
        Resp wrongHeader = api.send("POST", "/session/refresh", null, "Origin", TestSupport.ORIGIN, "X-DW-Auth", "0", "Cookie", c);
        for (Resp r : List.of(noOrigin, badOrigin, noHeader, wrongHeader)) {
            assertThat(r.status()).isEqualTo(403);
            assertThat(r.code()).isEqualTo("act012");
        }
        Resp logoutBadOrigin = api.send("POST", "/session/logout", null, "Origin", "https://evil.example", "X-DW-Auth", "1", "Cookie", c);
        assertThat(logoutBadOrigin.status()).isEqualTo(403);
        // The rejected calls neither rotated nor revoked anything.
        assertThat(api.refresh(cookie).status()).isEqualTo(200);
        // Second allowed origin (local stack) works too.
        String next = api.register(freshEmail(), PASSWORD, freshIp()).refreshCookie();
        assertThat(api.send("POST", "/session/refresh", null, "Origin", "http://localhost:8088", "X-DW-Auth", "1",
                "Cookie", "dw_rt=" + next).status()).isEqualTo(200);
    }

    // ---- Google sign-in --------------------------------------------------------------------------------------

    @Test
    void googleCreatesANewAccount() {
        Resp r = api.google(googleToken("sub-new-" + System.nanoTime(), freshEmail(), true), freshIp());
        assertThat(r.status()).isEqualTo(200);
        JsonNode account = r.body().path("data").path("account");
        assertThat(account.path("nickname").asText()).matches("^勇者\\d{3}$");
        assertThat(account.path("loginMethods").toString()).isEqualTo("[\"google\"]");
        assertThat(r.refreshCookie()).isNotBlank();
        assertThat(r.body().toString()).doesNotContain("@");
    }

    @Test
    void googleFindsTheAccountBySubject() {
        String sub = "sub-existing-" + System.nanoTime();
        Resp first = api.google(googleToken(sub, freshEmail(), true), freshIp());
        // Same Google account, its email changed meanwhile: still the same platform account.
        Resp second = api.google(googleToken(sub, freshEmail(), true), freshIp());
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.body().path("data").path("account").path("id").asText())
                .isEqualTo(first.body().path("data").path("account").path("id").asText());
    }

    @Test
    void googleTakesOverAnUnverifiedPasswordAccount() {
        String email = freshEmail();
        Resp reg = registerOk(email);
        String accountId = reg.body().path("data").path("account").path("id").asText();
        String oldCookie = reg.refreshCookie();
        String otherCookie = api.login(email, PASSWORD, freshIp()).refreshCookie();

        Resp g = api.google(googleToken("sub-takeover-" + System.nanoTime(), email.toUpperCase(), true), freshIp());
        assertThat(g.status()).isEqualTo(200);
        assertThat(g.body().path("data").path("account").path("id").asText()).isEqualTo(accountId);
        assertThat(g.body().path("data").path("account").path("loginMethods").toString()).isEqualTo("[\"google\"]");

        assertThat(api.login(email, PASSWORD, freshIp()).status()).isEqualTo(401);
        assertThat(api.refresh(oldCookie).status()).isEqualTo(401);
        assertThat(api.refresh(otherCookie).status()).isEqualTo(401);
        assertThat(api.refresh(g.refreshCookie()).status()).isEqualTo(200);
        // Registering the address again is refused: it belongs to the Google account now.
        assertThat(api.register(email, PASSWORD, freshIp()).status()).isEqualTo(409);
    }

    @Test
    void googleRejectsUnverifiedEmailWrongAudienceAndBadTokens() {
        Resp unverified = api.google(googleToken("sub-unverified", freshEmail(), false), freshIp());
        assertThat(unverified.status()).isEqualTo(401);
        assertThat(unverified.code()).isEqualTo("act009");

        Resp wrongAud = api.google(googleToken("sub-aud", freshEmail(), true, "someone-else.apps.googleusercontent.com"), freshIp());
        assertThat(wrongAud.status()).isEqualTo(401);
        assertThat(wrongAud.code()).isEqualTo("act009");

        Resp wrongIss = api.google(String.join("|", "gtest", "sub-iss", freshEmail(), "true", TestSupport.CLIENT_ID,
                "https://evil.example"), freshIp());
        assertThat(wrongIss.status()).isEqualTo(401);

        assertThat(api.google("garbage", freshIp()).status()).isEqualTo(401);
        assertThat(api.send("POST", "/session/google", "{}", "X-Forwarded-For", freshIp()).status()).isEqualTo(401);
    }

    @Test
    void googleUnverifiedDoesNotTakeOver() {
        String email = freshEmail();
        Resp reg = registerOk(email);
        assertThat(api.google(googleToken("sub-no-takeover", email, false), freshIp()).status()).isEqualTo(401);
        assertThat(api.login(email, PASSWORD, freshIp()).status()).isEqualTo(200);
        assertThat(api.refresh(reg.refreshCookie()).status()).isEqualTo(200);
    }

    // ---- Profile and tokens ----------------------------------------------------------------------------------

    @Test
    void meReturnsProfileWithoutEmail() {
        String email = freshEmail();
        Resp reg = registerOk(email);
        Resp me = api.me(reg.accessToken());
        assertThat(me.status()).isEqualTo(200);
        JsonNode data = me.body().path("data");
        assertThat(data.path("id").asText()).isEqualTo(reg.body().path("data").path("account").path("id").asText());
        assertThat(data.has("nickname")).isTrue();
        assertThat(data.has("loginMethods")).isTrue();
        assertThat(data.has("email")).isFalse();
        assertThat(me.body().toString()).doesNotContain(email).doesNotContain("@");

        assertThat(api.me(null).status()).isEqualTo(401);
        assertThat(api.me("not.a.jwt").status()).isEqualTo(401);
        String tampered = reg.accessToken().substring(0, reg.accessToken().length() - 4) + "AAAA";
        assertThat(api.me(tampered).status()).isEqualTo(401);
    }

    @Test
    void accessTokenIsEs256WithoutEmailAndVerifiesAgainstJwks() throws Exception {
        String email = freshEmail();
        Resp reg = registerOk(email);
        SignedJWT jwt = SignedJWT.parse(reg.accessToken());
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(jwt.getHeader().getKeyID()).isNotBlank();

        Resp jwksResp = api.send("GET", "/.well-known/jwks.json", null);
        assertThat(jwksResp.status()).isEqualTo(200);
        assertThat(jwksResp.body().toString()).doesNotContain("\"d\"");
        JWKSet set = JWKSet.parse(jwksResp.body().toString());
        ECKey publicKey = (ECKey) set.getKeyByKeyId(jwt.getHeader().getKeyID());
        assertThat(publicKey).isNotNull();
        assertThat(publicKey.isPrivate()).isFalse();
        assertThat(jwt.verify(new ECDSAVerifier(publicKey))).isTrue();

        Map<String, Object> claims = jwt.getJWTClaimsSet().getClaims();
        assertThat(claims).doesNotContainKey("email");
        assertThat(jwt.getPayload().toString()).doesNotContain(email).doesNotContain("@");
        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo(reg.body().path("data").path("account").path("id").asText());
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("daywar.net");
        assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("vers", "gmk");
        assertThat(jwt.getJWTClaimsSet().getStringClaim("nickname")).matches("^勇者\\d{3}$");
        long ttl = jwt.getJWTClaimsSet().getExpirationTime().getTime() - jwt.getJWTClaimsSet().getIssueTime().getTime();
        assertThat(ttl).isEqualTo(15 * 60 * 1000L);
    }

    @Test
    void nicknameBoundaries() {
        Resp reg = registerOk(freshEmail());
        String token = reg.accessToken();
        assertThat(api.patchNickname(token, "").status()).isEqualTo(400);
        assertThat(api.patchNickname(token, "   ").status()).isEqualTo(400);
        assertThat(api.patchNickname(token, "　　").status()).isEqualTo(400);
        assertThat(api.patchNickname(token, null).status()).isEqualTo(400);
        assertThat(api.patchNickname(token, "a".repeat(13)).code()).isEqualTo("act003");
        assertThat(api.patchNickname(token, "勇".repeat(13)).status()).isEqualTo(400);

        Resp one = api.patchNickname(token, "K");
        assertThat(one.status()).isEqualTo(200);
        assertThat(one.body().path("data").path("account").path("nickname").asText()).isEqualTo("K");

        Resp twelve = api.patchNickname(token, "  " + "龍".repeat(12) + "  ");
        assertThat(twelve.status()).isEqualTo(200);
        assertThat(twelve.body().path("data").path("account").path("nickname").asText()).isEqualTo("龍".repeat(12));
        // The new access token carries the new nickname.
        assertThat(api.me(twelve.accessToken()).body().path("data").path("nickname").asText()).isEqualTo("龍".repeat(12));
        assertThat(api.me(token).body().path("data").path("nickname").asText()).isEqualTo("龍".repeat(12));
        assertThat(api.patchNickname("bad-token", "X").status()).isEqualTo(401);
    }

    @Test
    void nicknameRejectsBannedWordsAndHiddenCharacters() {
        Resp reg = registerOk(freshEmail());
        String token = reg.accessToken();
        // Banned words (application-test.yml: 禁字, badword), also inside a longer name and in full-width / upper case.
        assertThat(api.patchNickname(token, "禁字").code()).isEqualTo("act015");
        assertThat(api.patchNickname(token, "我是禁字王").code()).isEqualTo("act015");
        assertThat(api.patchNickname(token, "ＢＡＤword").code()).isEqualTo("act015");
        assertThat(api.patchNickname(token, "ＢＡＤword").status()).isEqualTo(400);
        // Zero-width, non-breaking and ideographic spaces inside the name.
        assertThat(api.patchNickname(token, "a\u200Bb").code()).isEqualTo("act015");
        assertThat(api.patchNickname(token, "a\u00A0b").code()).isEqualTo("act015");
        assertThat(api.patchNickname(token, "a\u3000b").code()).isEqualTo("act015");
        assertThat(api.patchNickname(token, "a\tb").code()).isEqualTo("act015");
        // Nothing changed; a plain space and a name shared with another account are fine (no uniqueness).
        assertThat(api.me(token).body().path("data").path("nickname").asText()).matches("^勇者\\d{3}$");
        assertThat(api.patchNickname(token, "a b").status()).isEqualTo(200);
        Resp other = registerOk(freshEmail());
        assertThat(api.patchNickname(other.accessToken(), "a b").status()).isEqualTo(200);
    }

    @Test
    void healthAndUnknownPaths() {
        Resp health = api.send("GET", "/health", null);
        assertThat(health.status()).isEqualTo(200);
        assertThat(health.body().path("data").path("status").asText()).isEqualTo("up");
        Resp missing = api.send("GET", "/nope", null);
        assertThat(missing.status()).isEqualTo(404);
        assertThat(missing.code()).isEqualTo("act014");
    }
}
