package net.daywar.account.web;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.daywar.account.config.AccountProperties;
import net.daywar.account.security.TokenService;
import net.daywar.account.service.AccountService;
import net.daywar.account.service.AccountService.Profile;
import net.daywar.account.service.AccountService.Session;
import net.daywar.account.service.RefreshTokenService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Account API, prefix /api/acct/v1. Every response is no-store. */
@RestController
@RequestMapping("/api/acct/v1")
public class AccountController {

    private final AccountService service;
    private final TokenService tokens;
    private final RefreshTokenService refreshTokens;
    private final ClientIpResolver clientIp;
    private final AccountProperties properties;
    private final JdbcTemplate jdbc;

    public AccountController(AccountService service, TokenService tokens, RefreshTokenService refreshTokens,
                             ClientIpResolver clientIp, AccountProperties properties, JdbcTemplate jdbc) {
        this.service = service;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.clientIp = clientIp;
        this.properties = properties;
        this.jdbc = jdbc;
    }

    public record CredentialsRequest(String email, String password) {
    }

    public record GoogleRequest(String idToken) {
    }

    public record NicknameRequest(String nickname) {
    }

    public record SessionResponse(String accessToken, String tokenType, long expiresIn, Profile account) {

        static SessionResponse of(Session s) {
            return new SessionResponse(s.accessToken().token(), "Bearer", s.accessToken().expiresInSeconds(), s.account());
        }
    }

    @PostMapping("/accounts")
    public ResponseEntity<ApiResponse<SessionResponse>> register(@RequestBody(required = false) CredentialsRequest body,
                                                                 HttpServletRequest request) {
        CredentialsRequest b = body == null ? new CredentialsRequest(null, null) : body;
        Session session = service.register(b.email(), b.password(), clientIp.resolve(request));
        return withCookie(HttpStatus.CREATED, ApiResponse.created(SessionResponse.of(session)), session.refreshToken());
    }

    @PostMapping("/session/password")
    public ResponseEntity<ApiResponse<SessionResponse>> loginWithPassword(
            @RequestBody(required = false) CredentialsRequest body, HttpServletRequest request) {
        CredentialsRequest b = body == null ? new CredentialsRequest(null, null) : body;
        Session session = service.loginWithPassword(b.email(), b.password(), clientIp.resolve(request));
        return withCookie(HttpStatus.OK, ApiResponse.ok(SessionResponse.of(session)), session.refreshToken());
    }

    @PostMapping("/session/google")
    public ResponseEntity<ApiResponse<SessionResponse>> loginWithGoogle(@RequestBody(required = false) GoogleRequest body,
                                                                        HttpServletRequest request) {
        Session session = service.loginWithGoogle(body == null ? null : body.idToken(), clientIp.resolve(request));
        return withCookie(HttpStatus.OK, ApiResponse.ok(SessionResponse.of(session)), session.refreshToken());
    }

    /** Cookie only (no body). CSRF: allowed Origin + X-DW-Auth: 1 on top of SameSite=Strict. */
    @PostMapping("/session/refresh")
    public ResponseEntity<?> refresh(HttpServletRequest request) {
        requireSameSiteCaller(request);
        String raw = readCookie(request);
        Session session;
        try {
            session = service.refresh(raw);
        } catch (ApiException ex) {
            // Dead cookie: clear it so the browser stops sending it.
            return ResponseEntity.status(ex.errorCode().status())
                    .cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.SET_COOKIE, clearCookie().toString())
                    .body(ApiResponse.error(ex.errorCode()));
        }
        return withCookie(HttpStatus.OK, ApiResponse.ok(SessionResponse.of(session)), session.refreshToken());
    }

    @PostMapping("/session/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        requireSameSiteCaller(request);
        service.logout(readCookie(request));
        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, clearCookie().toString())
                .build();
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<Profile>> me(HttpServletRequest request) {
        return noStore(HttpStatus.OK, ApiResponse.ok(service.profile(bearer(request))));
    }

    @PatchMapping("/me")
    public ResponseEntity<ApiResponse<SessionResponse>> updateMe(@RequestBody(required = false) NicknameRequest body,
                                                                 HttpServletRequest request) {
        UUID accountId = bearer(request);
        Session session = service.updateNickname(accountId, body == null ? null : body.nickname());
        return noStore(HttpStatus.OK, ApiResponse.ok(SessionResponse.of(session)));
    }

    /** Standard JWKS document (not wrapped in the envelope): games verify access tokens with it. */
    @GetMapping(value = "/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePublic())
                .body(tokens.jwks());
    }

    /** Liveness + database check for the compose healthcheck. */
    @GetMapping("/health")
    public ResponseEntity<ApiResponse<Map<String, String>>> health() {
        jdbc.queryForObject("SELECT 1", Integer.class);
        return noStore(HttpStatus.OK, ApiResponse.ok(Map.of("status", "up")));
    }

    private UUID bearer(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }
        return tokens.verify(header.substring(7).trim()).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED));
    }

    private void requireSameSiteCaller(HttpServletRequest request) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        List<String> allowed = properties.allowedOrigins();
        if (origin == null || allowed == null || !allowed.contains(origin) || !"1".equals(request.getHeader("X-DW-Auth"))) {
            throw new ApiException(ErrorCode.FORBIDDEN_ORIGIN);
        }
    }

    private String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (properties.cookie().name().equals(c.getName())) {
                return c.getValue();
            }
        }
        return null;
    }

    private <T> ResponseEntity<T> withCookie(HttpStatus status, T body, String refreshToken) {
        ResponseCookie cookie = ResponseCookie.from(properties.cookie().name(), refreshToken)
                .httpOnly(true)
                .secure(properties.cookie().secure())
                .sameSite("Strict")
                .path(properties.cookie().path())
                .maxAge(refreshTokens.ttl())
                .build();
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(body);
    }

    private ResponseCookie clearCookie() {
        return ResponseCookie.from(properties.cookie().name(), "")
                .httpOnly(true)
                .secure(properties.cookie().secure())
                .sameSite("Strict")
                .path(properties.cookie().path())
                .maxAge(0)
                .build();
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
}
