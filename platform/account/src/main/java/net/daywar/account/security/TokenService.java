package net.daywar.account.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.daywar.account.config.AccountProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Issues and verifies access tokens: JWT, ES256, header kid, sub = account UUID, iss / aud from configuration,
 * nickname claim and the integer sponsorTier claim (0 / 1 / 2). Never carries an email address.
 */
@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);

    private final AccountProperties properties;
    private final Clock clock;
    private final ECKey key;
    private final ECDSASigner signer;
    private final ECDSAVerifier verifier;
    private final Map<String, Object> jwks;

    public TokenService(AccountProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        AccountProperties.Jwt jwt = properties.jwt();
        this.key = SigningKeyLoader.load(jwt.privateKey(), jwt.privateKeyFile(), jwt.allowDevKey());
        try {
            this.signer = new ECDSASigner(key);
            this.verifier = new ECDSAVerifier(key.toECPublicKey());
        } catch (JOSEException ex) {
            throw new IllegalStateException("signing key rejected", ex);
        }
        this.jwks = new JWKSet(key.toPublicJWK()).toJSONObject();
        log.info("signing key loaded kid={} dev_key={}", key.getKeyID(), SigningKeyLoader.DEV_KEY_ID.equals(key.getKeyID()));
    }

    public record AccessToken(String token, long expiresInSeconds) {
    }

    /** sponsorTier: 0 none, 1 any paid sponsorship, 2 cumulative total at or above the tier-2 threshold. */
    public AccessToken issue(UUID accountId, String nickname, int sponsorTier) {
        Instant now = clock.instant();
        Instant expires = now.plus(properties.accessTokenTtl());
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(properties.issuer())
                .subject(accountId.toString())
                .audience(properties.audiences())
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now))
                .expirationTime(Date.from(expires))
                .jwtID(UUID.randomUUID().toString())
                .claim("nickname", nickname)
                .claim("sponsorTier", sponsorTier)
                .build();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(JOSEObjectType.JWT)
                .keyID(key.getKeyID())
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException ex) {
            throw new IllegalStateException("cannot sign access token", ex);
        }
        return new AccessToken(jwt.serialize(), properties.accessTokenTtl().toSeconds());
    }

    /** Account id of a valid, unexpired token issued by this service; empty otherwise. */
    public Optional<UUID> verify(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm())
                    || !key.getKeyID().equals(jwt.getHeader().getKeyID())
                    || !jwt.verify(verifier)) {
                return Optional.empty();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Instant now = clock.instant();
            if (!properties.issuer().equals(claims.getIssuer())
                    || claims.getExpirationTime() == null
                    || !claims.getExpirationTime().toInstant().isAfter(now)
                    || (claims.getNotBeforeTime() != null && claims.getNotBeforeTime().toInstant().isAfter(now.plusSeconds(60)))) {
                return Optional.empty();
            }
            return Optional.of(UUID.fromString(claims.getSubject()));
        } catch (ParseException | JOSEException | IllegalArgumentException | NullPointerException ex) {
            return Optional.empty();
        }
    }

    public Map<String, Object> jwks() {
        return jwks;
    }
}
