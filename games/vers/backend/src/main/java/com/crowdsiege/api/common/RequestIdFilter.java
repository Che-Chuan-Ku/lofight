package com.crowdsiege.api.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Puts the request id into the logging MDC as {@code trace.id} (an ECS field) for the whole request, so every log line
 * of one request can be joined with the edge gateway's and nginx's access logs. The edge gateway sets X-Request-Id; a
 * missing or malformed value is replaced by a generated one. Runs before every other filter (JwtTokenFilter included).
 * Responses are not changed.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Request-Id";
    static final String MDC_KEY = "trace.id";
    private static final Pattern VALID = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        MDC.put(MDC_KEY, requestId(request.getHeader(HEADER)));
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.clear();
        }
    }

    static String requestId(String header) {
        return header != null && VALID.matcher(header).matches() ? header : UUID.randomUUID().toString();
    }
}
