package com.crowdsiege.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Platform account access tokens (SSO phase 2). The game only verifies them with the platform's public key; it never
 * signs a token itself.
 *
 * @param publicKey ES256 (P-256) public key: PEM, PEM with literal \n, or the whole PEM base64-encoded on one line
 *                  (ACCOUNT_JWT_PUBLIC_KEY). Missing or invalid: startup fails.
 * @param issuer    expected "iss" (ACCOUNT_JWT_ISSUER, default daywar.net)
 * @param audience  audience this game must find in "aud"
 */
@ConfigurationProperties(prefix = "account-jwt")
public record AccountJwtProperties(String publicKey, String issuer, String audience) {
}
