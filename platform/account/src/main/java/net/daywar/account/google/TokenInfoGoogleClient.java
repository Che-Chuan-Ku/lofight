package net.daywar.account.google;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.Optional;
import net.daywar.account.config.AccountProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Same approach as games/vers GoogleTokenInfoVerifier: Google's tokeninfo endpoint checks the signature and expiry
 * and returns the claims. The token is sent as a query parameter (as tokeninfo requires) and is never logged.
 */
@Component
public class TokenInfoGoogleClient implements GoogleTokenClient {

    private static final Logger log = LoggerFactory.getLogger(TokenInfoGoogleClient.class);

    private final RestClient restClient;
    private final String tokenInfoUrl;

    public TokenInfoGoogleClient(AccountProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(5).toMillis());
        factory.setReadTimeout((int) Duration.ofSeconds(10).toMillis());
        this.restClient = RestClient.builder().requestFactory(factory).build();
        this.tokenInfoUrl = properties.google().tokenInfoUrl();
    }

    @Override
    public Optional<GoogleClaims> fetch(String idToken) {
        try {
            JsonNode info = restClient.get()
                    .uri(UriComponentsBuilder.fromHttpUrl(tokenInfoUrl).queryParam("id_token", idToken).build().toUri())
                    .retrieve()
                    .body(JsonNode.class);
            if (info == null) {
                return Optional.empty();
            }
            return Optional.of(new GoogleClaims(
                    info.path("sub").asText(""),
                    info.path("aud").asText(""),
                    info.path("iss").asText(""),
                    info.path("email").asText(""),
                    "true".equalsIgnoreCase(info.path("email_verified").asText(""))));
        } catch (RestClientException ex) {
            // Status / class only: the exception text would contain the request URI, i.e. the token.
            log.warn("google_tokeninfo_failed type={}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
