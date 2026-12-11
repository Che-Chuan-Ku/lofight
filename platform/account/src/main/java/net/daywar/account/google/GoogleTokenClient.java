package net.daywar.account.google;

import java.util.Optional;

/**
 * Fetches the claims of a Google id_token whose signature and expiry Google has confirmed. The caller still checks
 * aud, iss and email_verified (AccountService), so a test double only replaces the network call.
 */
public interface GoogleTokenClient {

    record GoogleClaims(String sub, String aud, String iss, String email, boolean emailVerified) {
    }

    /** Empty when Google does not accept the token or cannot be reached. */
    Optional<GoogleClaims> fetch(String idToken);
}
