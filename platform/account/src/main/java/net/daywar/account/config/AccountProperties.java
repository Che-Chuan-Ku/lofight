package net.daywar.account.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** All settings under {@code account.*} (application.yml documents each one). */
@ConfigurationProperties(prefix = "account")
public record AccountProperties(
        String issuer,
        List<String> audiences,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Duration refreshTokenGrace,
        Jwt jwt,
        Cookie cookie,
        List<String> allowedOrigins,
        Google google,
        Limits limits,
        ClientIp clientIp,
        Nickname nickname) {

    public record Jwt(String privateKey, String privateKeyFile, boolean allowDevKey) {
    }

    public record Cookie(String name, String path, boolean secure) {
    }

    public record Google(String clientId, String tokenInfoUrl) {

        public boolean enabled() {
            return clientId != null && !clientId.isBlank();
        }
    }

    public record Limits(int registerPerIp, Duration registerWindow, int loginPerIp, Duration loginWindow,
                         int lockAfterFailures, Duration lockDuration) {
    }

    public record ClientIp(int trustedHops) {
    }

    /** Words a nickname may not contain (compared after NFKC + lower case). Empty list = none. */
    public record Nickname(List<String> bannedWords) {
    }
}
