package net.daywar.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.daywar.account.google.GoogleTokenClient;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Shared helpers: a raw HTTP client (full control over Origin / Cookie headers) and the Google test double. */
final class TestSupport {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String CLIENT_ID = "test-client-id.apps.googleusercontent.com";
    static final String ORIGIN = "https://daywar.net";
    private static final AtomicInteger IP = new AtomicInteger(1);
    private static final AtomicInteger EMAIL = new AtomicInteger(1);

    private TestSupport() {
    }

    /** Unique client address per call site, so one test's rate-limit counters never touch another's. */
    static String freshIp() {
        int n = IP.getAndIncrement();
        return "203.0." + (n / 250) + "." + (n % 250 + 1);
    }

    static String freshEmail() {
        return "player" + EMAIL.getAndIncrement() + "-" + System.nanoTime() + "@example.com";
    }

    /** Google test double: the "id token" spells out its claims: gtest|sub|email|emailVerified|aud|iss. */
    @TestConfiguration
    static class GoogleStubConfig {

        @Bean
        @Primary
        GoogleTokenClient googleStub() {
            return idToken -> {
                String[] p = idToken.split("\\|", -1);
                if (p.length != 6 || !"gtest".equals(p[0])) {
                    return Optional.empty();
                }
                return Optional.of(new GoogleTokenClient.GoogleClaims(p[1], p[4], p[5], p[2], Boolean.parseBoolean(p[3])));
            };
        }
    }

    static String googleToken(String sub, String email, boolean verified) {
        return googleToken(sub, email, verified, CLIENT_ID);
    }

    static String googleToken(String sub, String email, boolean verified, String aud) {
        return String.join("|", "gtest", sub, email, Boolean.toString(verified), aud, "https://accounts.google.com");
    }

    record Resp(int status, JsonNode body, List<String> setCookies, Map<String, List<String>> headers) {

        String code() {
            return body == null ? null : body.path("code").asText(null);
        }

        String accessToken() {
            return body.path("data").path("accessToken").asText(null);
        }

        /** Value of the refresh cookie set by this response, null when none was set. */
        String refreshCookie() {
            for (String c : setCookies) {
                if (c.startsWith("dw_rt=")) {
                    return c.substring("dw_rt=".length(), c.indexOf(';'));
                }
            }
            return null;
        }

        String refreshCookieHeader() {
            return setCookies.stream().filter(c -> c.startsWith("dw_rt=")).findFirst().orElse(null);
        }
    }

    record RawResp(int status, String body, String location) {
    }

    static final class Api {

        private final HttpClient http = HttpClient.newHttpClient();
        private final String base;

        Api(int port) {
            this.base = "http://localhost:" + port + "/api/acct/v1";
        }

        Resp send(String method, String path, Object body, String... headers) {
            try {
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
                if (body != null) {
                    b.header("Content-Type", "application/json");
                    b.method(method, HttpRequest.BodyPublishers.ofString(
                            body instanceof String s ? s : JSON.writeValueAsString(body)));
                } else {
                    b.method(method, HttpRequest.BodyPublishers.noBody());
                }
                for (int i = 0; i + 1 < headers.length; i += 2) {
                    if (headers[i + 1] != null) {
                        b.header(headers[i], headers[i + 1]);
                    }
                }
                HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                JsonNode json = r.body() == null || r.body().isBlank() ? null : JSON.readTree(r.body());
                List<String> cookies = new ArrayList<>(r.headers().allValues("set-cookie"));
                return new Resp(r.statusCode(), json, cookies, r.headers().map());
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        }

        Resp register(String email, String password, String ip) {
            return send("POST", "/accounts", Map.of("email", email, "password", password), "X-Forwarded-For", ip);
        }

        Resp login(String email, String password, String ip) {
            return send("POST", "/session/password", Map.of("email", email, "password", password), "X-Forwarded-For", ip);
        }

        Resp google(String idToken, String ip) {
            return send("POST", "/session/google", Map.of("idToken", idToken), "X-Forwarded-For", ip);
        }

        Resp refresh(String cookie) {
            return send("POST", "/session/refresh", null, "Origin", ORIGIN, "X-DW-Auth", "1",
                    "Cookie", cookie == null ? null : "dw_rt=" + cookie);
        }

        Resp logout(String cookie) {
            return send("POST", "/session/logout", null, "Origin", ORIGIN, "X-DW-Auth", "1",
                    "Cookie", cookie == null ? null : "dw_rt=" + cookie);
        }

        /** application/x-www-form-urlencoded POST (ECPay callbacks): no token, no cookie, no Origin. */
        RawResp postForm(String path, Map<String, String> form) {
            try {
                String body = form.entrySet().stream()
                        .map(e -> java.net.URLEncoder.encode(e.getKey(), java.nio.charset.StandardCharsets.UTF_8) + "="
                                + java.net.URLEncoder.encode(e.getValue(), java.nio.charset.StandardCharsets.UTF_8))
                        .collect(java.util.stream.Collectors.joining("&"));
                HttpRequest r = HttpRequest.newBuilder(URI.create(base + path))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                HttpResponse<String> res = http.send(r, HttpResponse.BodyHandlers.ofString());
                return new RawResp(res.statusCode(), res.body(), res.headers().firstValue("location").orElse(null));
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        }

        Resp me(String accessToken) {
            return send("GET", "/me", null, "Authorization", accessToken == null ? null : "Bearer " + accessToken);
        }

        Resp patchNickname(String accessToken, Object nickname) {
            return send("PATCH", "/me", nickname == null ? "{}" : Map.of("nickname", nickname),
                    "Authorization", "Bearer " + accessToken);
        }
    }
}
