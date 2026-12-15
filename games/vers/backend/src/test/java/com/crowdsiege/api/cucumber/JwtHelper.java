package com.crowdsiege.api.cucumber;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Jwks;
import io.jsonwebtoken.security.Keys;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Test-side issuer of platform account access tokens (SSO phase 2): JWT ES256 signed with the test-only key pair
 * (src/test/resources/keys), header kid = RFC 7638 thumbprint, iss daywar.net, aud [vers, gmk], sub = account UUID,
 * nickname claim, optional sponsorTier claim, 15 minutes; times follow the scenario clock. Also forges the malformed tokens the rejection
 * scenarios need (wrong aud / iss / alg / key, tampered payload, the former game HS256 token).
 */
@Component
public class JwtHelper {

    public static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(15);
    private static final List<String> AUDIENCES = List.of("vers", "gmk");
    /** HS256 secret of the former game tokens (application-test.yml before SSO phase 2). */
    private static final String LEGACY_SECRET = "crowd-siege-test-secret-key-do-not-use-in-production-0123456789";

    private final PrivateKey privateKey;
    private final PrivateKey otherPrivateKey;
    private final String keyId;
    private final String issuer;
    private final MutableClock clock;
    private final JdbcTemplate jdbc;

    public JwtHelper(@Value("${account-jwt.public-key}") String publicKeyPem,
                     @Value("${account-jwt.issuer}") String issuer, MutableClock clock, JdbcTemplate jdbc) {
        this.privateKey = readPrivateKey("keys/test-only-es256.pem");
        this.otherPrivateKey = readPrivateKey("keys/test-only-other-es256.pem");
        this.keyId = Jwks.builder().key(readPublicKey(publicKeyPem)).idFromThumbprint().build().getId();
        this.issuer = issuer;
        this.clock = clock;
        this.jdbc = jdbc;
    }

    /**
     * Account, nickname and sponsorTier claim a token is issued for. sponsorTier null = the claim is left out; any other
     * object (also an invalid one such as "2", 1.5 or 5) is written as is.
     */
    public record TokenSubject(UUID accountId, String nickname, Object sponsorTier) {

        public TokenSubject(UUID accountId, String nickname) {
            this(accountId, nickname, null);
        }

        public TokenSubject withSponsorTier(Object tier) {
            return new TokenSubject(accountId, nickname, tier);
        }
    }

    /** Subject of an existing player: its account_id and current nickname snapshot. */
    public TokenSubject subjectOf(Long playerId) {
        Map<String, Object> row = jdbc.queryForMap("SELECT account_id, nickname FROM players WHERE id = ?", playerId);
        UUID accountId = (UUID) row.get("account_id");
        if (accountId == null) {
            throw new IllegalStateException("player " + playerId + " has no account_id");
        }
        return new TokenSubject(accountId, (String) row.get("nickname"));
    }

    public String generateToken(Long playerId) {
        return generateToken(subjectOf(playerId));
    }

    public String generateToken(TokenSubject subject) {
        Instant now = clock.instant();
        return valid(subject, now, now.plus(ACCESS_TOKEN_TTL)).compact();
    }

    public String generateExpiredToken(Long playerId) {
        Instant now = clock.instant();
        // Expired beyond the verifier's 30 s clock skew.
        return valid(subjectOf(playerId), now.minus(ACCESS_TOKEN_TTL).minusSeconds(120), now.minusSeconds(120))
                .compact();
    }

    /** The former game token: HS256 with the old shared secret, subject = internal player id. */
    public String generateLegacyGameToken(Long playerId) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(String.valueOf(playerId))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ACCESS_TOKEN_TTL)))
                .signWith(Keys.hmacShaKeyFor(LEGACY_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    /** A platform-style token for the player with exactly one defect (see 驗證存取權杖.feature). */
    public String generateDefectiveToken(Long playerId, String defect) {
        TokenSubject subject = subjectOf(playerId);
        Instant now = clock.instant();
        Instant exp = now.plus(ACCESS_TOKEN_TTL);
        return switch (defect) {
            case "aud 不含 vers" -> base(subject, now, List.of("gmk")).expiration(Date.from(exp))
                    .signWith(privateKey, Jwts.SIG.ES256).compact();
            case "iss 不符" -> base(subject, now).expiration(Date.from(exp)).issuer("evil.example")
                    .signWith(privateKey, Jwts.SIG.ES256).compact();
            case "演算法為 HS256" -> base(subject, now).expiration(Date.from(exp))
                    .signWith(Keys.hmacShaKeyFor(LEGACY_SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                    .compact();
            case "演算法為 none" -> unsecured(subject, now, exp);
            case "以其他金鑰簽署" -> base(subject, now).expiration(Date.from(exp))
                    .signWith(otherPrivateKey, Jwts.SIG.ES256).compact();
            case "payload 被竄改" -> tamper(valid(subject, now, exp).compact());
            case "缺少 exp" -> base(subject, now).signWith(privateKey, Jwts.SIG.ES256).compact();
            case "缺少 nickname" -> base(new TokenSubject(subject.accountId(), null), now).expiration(Date.from(exp))
                    .signWith(privateKey, Jwts.SIG.ES256).compact();
            case "sub 不是 UUID" -> base(subject, now).expiration(Date.from(exp)).subject(String.valueOf(playerId))
                    .signWith(privateKey, Jwts.SIG.ES256).compact();
            default -> throw new IllegalArgumentException("unknown token defect: " + defect);
        };
    }

    private JwtBuilder valid(TokenSubject subject, Instant issuedAt, Instant expiresAt) {
        return base(subject, issuedAt).expiration(Date.from(expiresAt)).signWith(privateKey, Jwts.SIG.ES256);
    }

    private JwtBuilder base(TokenSubject subject, Instant issuedAt) {
        return base(subject, issuedAt, AUDIENCES);
    }

    /** Everything but exp; the caller adds exp and signs. */
    private JwtBuilder base(TokenSubject subject, Instant issuedAt, List<String> audiences) {
        JwtBuilder builder = Jwts.builder()
                .header().keyId(keyId).type("JWT").and()
                .issuer(issuer)
                .subject(subject.accountId().toString())
                .issuedAt(Date.from(issuedAt))
                .notBefore(Date.from(issuedAt))
                .id(UUID.randomUUID().toString())
                .audience().add(audiences).and();
        if (subject.nickname() != null) {
            builder.claim("nickname", subject.nickname());
        }
        if (subject.sponsorTier() != null) {
            builder.claim("sponsorTier", subject.sponsorTier());
        }
        return builder;
    }

    private String unsecured(TokenSubject subject, Instant now, Instant exp) {
        Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
        String header = enc.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = enc.encodeToString(("{\"iss\":\"" + issuer + "\",\"sub\":\"" + subject.accountId()
                + "\",\"aud\":[\"vers\",\"gmk\"],\"iat\":" + now.getEpochSecond() + ",\"exp\":" + exp.getEpochSecond()
                + ",\"nickname\":\"" + subject.nickname() + "\"}").getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".";
    }

    /** Same header and signature, payload re-encoded with another nickname. */
    private static String tamper(String token) {
        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String forged = payload.replaceFirst("\"nickname\":\"[^\"]*\"", "\"nickname\":\"forged\"");
        return parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(forged.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
    }

    private static PrivateKey readPrivateKey(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            String pem = new String(in.readAllBytes(), StandardCharsets.US_ASCII);
            byte[] der = Base64.getMimeDecoder().decode(pem.replaceAll("-----(BEGIN|END) PRIVATE KEY-----", ""));
            return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (IOException | java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("cannot read test key " + path, ex);
        }
    }

    private static PublicKey readPublicKey(String pem) {
        try {
            byte[] der = Base64.getMimeDecoder().decode(pem.replaceAll("-----(BEGIN|END) PUBLIC KEY-----", ""));
            return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("cannot read test public key", ex);
        }
    }
}
