package com.crowdsiege.api.security;

import com.crowdsiege.api.common.dto.ManageResponse;
import com.crowdsiege.api.common.exception.BusinessException;
import com.crowdsiege.api.common.exception.CommonErrorCode;
import com.crowdsiege.api.common.exception.ErrorCode;
import com.crowdsiege.api.security.PlatformTokenVerifier.PlatformAccount;
import com.crowdsiege.api.service.PlayerAccountService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Access token check (@cross 驗證存取權杖) for /api/** only. The token is a platform account access token
 * (PlatformTokenVerifier); a valid one is mapped to this game's player (created on first use, nickname snapshot
 * refreshed). Public paths skip the check, optional-auth paths (leaderboard and shop listing, readable signed out)
 * accept a missing token but still reject an invalid one, every other API path requires a valid token. Non-API paths
 * (the bundled front-end page) are not checked.
 */
@Component
public class JwtTokenFilter extends OncePerRequestFilter {

    public static final String CURRENT_USER_ID_ATTRIBUTE = "currentUserId";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String API_ROOT = "/api/";

    private final PlatformTokenVerifier tokenVerifier;
    private final PlayerAccountService playerAccountService;
    private final ObjectMapper objectMapper;
    private final String apiPrefix;
    private final Set<String> publicPaths;
    private final Set<String> optionalAuthGetPaths;

    public JwtTokenFilter(PlatformTokenVerifier tokenVerifier, PlayerAccountService playerAccountService,
                          ObjectMapper objectMapper, @Value("${api.prefix}") String apiPrefix) {
        this.tokenVerifier = tokenVerifier;
        this.playerAccountService = playerAccountService;
        this.objectMapper = objectMapper;
        this.apiPrefix = apiPrefix;
        this.publicPaths = Set.of(
                // ECPay callbacks are authenticated by CheckMacValue, not by a player token.
                apiPrefix + "/payments/ecpay/return",
                apiPrefix + "/payments/ecpay/payment-info",
                apiPrefix + "/payments/ecpay/order-result",
                // ECPay streamer-donation notification: authenticated by decryption + CheckMacValue.
                apiPrefix + "/ecpay/donate-notify");
        this.optionalAuthGetPaths = Set.of(
                apiPrefix + "/leaderboards",
                apiPrefix + "/shop-items");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        // Only /api/** is token-protected; the front-end page (/, /index.html) and other static paths are open.
        return !path.startsWith(API_ROOT) || publicPaths.contains(path) || path.startsWith(apiPrefix + "/internal/ops/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        boolean optional = "GET".equals(request.getMethod()) && optionalAuthGetPaths.contains(request.getRequestURI());
        if (header == null || header.isBlank()) {
            if (optional) {
                chain.doFilter(request, response);
            } else {
                writeError(response, CommonErrorCode.TOKEN_MISSING);
            }
            return;
        }
        try {
            request.setAttribute(CURRENT_USER_ID_ATTRIBUTE, authenticate(header));
        } catch (BusinessException ex) {
            writeError(response, ex.getErrorCode());
            return;
        }
        chain.doFilter(request, response);
    }

    private Long authenticate(String header) {
        if (!header.startsWith(BEARER_PREFIX)) {
            throw new BusinessException(CommonErrorCode.TOKEN_INVALID);
        }
        PlatformAccount account = tokenVerifier.verify(header.substring(BEARER_PREFIX.length()).trim());
        return playerAccountService.resolve(account.accountId(), account.nickname());
    }

    private void writeError(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.getHttpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(),
                ManageResponse.error(errorCode.getCode(), errorCode.getDefaultMessage()));
    }
}
