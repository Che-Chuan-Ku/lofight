package com.crowdsiege.api.security;

import com.crowdsiege.api.common.exception.BusinessException;
import com.crowdsiege.api.common.exception.CommonErrorCode;
import com.crowdsiege.api.config.AccountJwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.LocatorAdapter;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Jwks;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyFactory;
import java.security.interfaces.ECPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Verifies platform account access tokens (JWT ES256 signed by platform/account): signature with the configured
 * public key, alg = ES256 only, exp present and not passed, iss = configured issuer, aud contains this game's
 * audience, sub = account UUID, nickname claim present. The optional integer sponsorTier claim (0..2) is read leniently:
 * missing, non-integer or out of range means tier 0, never a rejection. Works offline: no call to the account service.
 */
@Service
public class PlatformTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(PlatformTokenVerifier.class);
    private static final String ES256 = "ES256";
    private static final int P256_FIELD_SIZE = 256;
    private static final long CLOCK_SKEW_SECONDS = 30;
    private static final int NICKNAME_MAX_LENGTH = 12;
    private static final int SPONSOR_TIER_MAX = 2;

    private final JwtParser parser;

    public PlatformTokenVerifier(AccountJwtProperties properties, Clock clock) {
        ECPublicKey publicKey = parsePublicKey(properties.publicKey());
        if (properties.issuer() == null || properties.issuer().isBlank()
                || properties.audience() == null || properties.audience().isBlank()) {
            throw new IllegalStateException("account-jwt.issuer and account-jwt.audience must be set");
        }
        this.parser = Jwts.parser()
                .keyLocator(new LocatorAdapter<Key>() {
                    @Override
                    protected Key locate(JwsHeader header) {
                        // Only ES256 is accepted, whatever else the key could verify.
                        if (!ES256.equals(header.getAlgorithm())) {
                            throw new UnsupportedJwtException("alg not allowed");
                        }
                        return publicKey;
                    }
                })
                .requireIssuer(properties.issuer())
                .requireAudience(properties.audience())
                .clockSkewSeconds(CLOCK_SKEW_SECONDS)
                .clock(() -> Date.from(clock.instant()))
                .build();
        String kid = Jwks.builder().key(publicKey).idFromThumbprint().build().getId();
        log.info("account_jwt_public_key_loaded kid={} issuer={} audience={}", kid, properties.issuer(),
                properties.audience());
    }

    /** Account behind a verified token: sub, the nickname claim and the sponsor tier claim (0 when absent). */
    public record PlatformAccount(UUID accountId, String nickname, int sponsorTier) {
    }

    /**
     * 401002 when expired, 401001 for anything else that is not a valid platform token for this game.
     */
    public PlatformAccount verify(String token) {
        Claims claims;
        try {
            claims = parser.parseSignedClaims(token).getPayload();
        } catch (ExpiredJwtException ex) {
            throw new BusinessException(CommonErrorCode.TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new BusinessException(CommonErrorCode.TOKEN_INVALID);
        }
        if (claims.getExpiration() == null || claims.getSubject() == null) {
            throw new BusinessException(CommonErrorCode.TOKEN_INVALID);
        }
        UUID accountId;
        try {
            accountId = UUID.fromString(claims.getSubject());
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(CommonErrorCode.TOKEN_INVALID);
        }
        Object rawNickname = claims.get("nickname");
        String nickname = rawNickname instanceof String s ? s.strip() : null;
        if (nickname == null || nickname.isEmpty() || nickname.codePointCount(0, nickname.length()) > NICKNAME_MAX_LENGTH) {
            throw new BusinessException(CommonErrorCode.TOKEN_INVALID);
        }
        return new PlatformAccount(accountId, nickname, sponsorTier(claims.get("sponsorTier")));
    }

    /**
     * Sponsor tier claim set by the platform account service: 0 none, 1 sponsored, 2 sponsored at the higher level.
     * Anything else (absent, not an integral number, out of 0..2) counts as 0 so an older token still works.
     */
    static int sponsorTier(Object raw) {
        if (!(raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte)) {
            return 0;
        }
        long value = ((Number) raw).longValue();
        return value >= 0 && value <= SPONSOR_TIER_MAX ? (int) value : 0;
    }

    /**
     * Accepts the PEM ("-----BEGIN PUBLIC KEY-----"), the PEM with literal \n, or the PEM file base64-encoded on one
     * line. The key must be an EC P-256 public key.
     */
    static ECPublicKey parsePublicKey(String configured) {
        if (configured == null || configured.isBlank()) {
            throw new IllegalStateException("ACCOUNT_JWT_PUBLIC_KEY is not set: the game cannot verify sign-ins");
        }
        String text = configured.strip().replace("\\n", "\n");
        if (!text.contains("-----BEGIN")) {
            try {
                text = new String(Base64.getMimeDecoder().decode(text), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("ACCOUNT_JWT_PUBLIC_KEY is neither a PEM nor a base64-encoded PEM");
            }
        }
        if (!text.contains("-----BEGIN PUBLIC KEY-----")) {
            throw new IllegalStateException("ACCOUNT_JWT_PUBLIC_KEY must be a PUBLIC KEY PEM (never the private key)");
        }
        String body = text.replaceAll("-----(BEGIN|END) PUBLIC KEY-----", "").replaceAll("\\s", "");
        try {
            byte[] der = Base64.getDecoder().decode(body);
            Key key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
            if (!(key instanceof ECPublicKey ec) || ec.getParams().getCurve().getField().getFieldSize() != P256_FIELD_SIZE) {
                throw new IllegalStateException("ACCOUNT_JWT_PUBLIC_KEY must be an EC P-256 key");
            }
            return ec;
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("ACCOUNT_JWT_PUBLIC_KEY cannot be parsed as an EC public key", ex);
        }
    }
}
