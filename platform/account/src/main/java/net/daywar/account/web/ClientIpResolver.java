package net.daywar.account.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import net.daywar.account.config.AccountProperties;
import org.springframework.stereotype.Component;

/**
 * Client address used for rate limiting.
 *
 * <p>Production: the edge gateway (YARP, default X-Forwarded transform = "Set") replaces any client-sent
 * X-Forwarded-For with the address of the connection it accepted, so the header holds exactly one trusted entry.
 * Local compose: platform nginx appends ($proxy_add_x_forwarded_for), so the right-most entry is the one nginx saw.
 * Either way the trusted value is the right-most {@code trusted-hops}-th entry; anything to its left was written by
 * the client and is ignored. Without the header (direct connection) the socket address is used.
 */
@Component
public class ClientIpResolver {

    private final int trustedHops;

    public ClientIpResolver(AccountProperties properties) {
        this.trustedHops = Math.max(0, properties.clientIp().trustedHops());
    }

    public String resolve(HttpServletRequest request) {
        if (trustedHops > 0) {
            List<String> entries = new ArrayList<>();
            Enumeration<String> headers = request.getHeaders("X-Forwarded-For");
            while (headers != null && headers.hasMoreElements()) {
                for (String part : headers.nextElement().split(",")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty()) {
                        entries.add(trimmed);
                    }
                }
            }
            if (entries.size() >= trustedHops) {
                return entries.get(entries.size() - trustedHops);
            }
        }
        return request.getRemoteAddr();
    }
}
