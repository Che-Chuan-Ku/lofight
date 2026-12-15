package net.daywar.account.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.UUID;
import net.daywar.account.security.TokenService;
import net.daywar.account.service.AccountService;
import net.daywar.account.sponsor.SponsorService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sponsorship API for the platform page /sponsor.html. Authenticated with the Bearer access token (same as /me); the
 * refresh cookie is never involved, so no Origin / X-DW-Auth check applies. Every response is no-store.
 */
@RestController
@RequestMapping("/api/acct/v1/sponsor")
public class SponsorController {

    private final SponsorService sponsor;
    private final TokenService tokens;
    private final AccountService accounts;

    public SponsorController(SponsorService sponsor, TokenService tokens, AccountService accounts) {
        this.sponsor = sponsor;
        this.tokens = tokens;
        this.accounts = accounts;
    }

    public record CreateOrderRequest(String planId) {
    }

    /** Open / plans for everybody; "me" (own total and tier) only with a valid token. A bad token is not an error here. */
    @GetMapping
    public ResponseEntity<ApiResponse<SponsorService.Status>> status(HttpServletRequest request) {
        UUID accountId = optionalBearer(request);
        return noStore(HttpStatus.OK, ApiResponse.ok(sponsor.status(accountId)));
    }

    @PostMapping("/orders")
    public ResponseEntity<ApiResponse<SponsorService.OrderCreated>> create(
            @RequestBody(required = false) CreateOrderRequest body, HttpServletRequest request) {
        UUID accountId = requireBearer(request);
        SponsorService.OrderCreated order = sponsor.create(accountId, body == null ? null : body.planId());
        return ResponseEntity.created(URI.create("/api/acct/v1/sponsor/orders/" + order.orderNo()))
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.created(order));
    }

    @GetMapping("/orders/{orderNo}")
    public ResponseEntity<ApiResponse<SponsorService.OrderDetail>> get(@PathVariable String orderNo,
                                                                       HttpServletRequest request) {
        UUID accountId = requireBearer(request);
        return noStore(HttpStatus.OK, ApiResponse.ok(sponsor.get(accountId, orderNo)));
    }

    private UUID requireBearer(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }
        UUID id = tokens.verify(header.substring(7).trim()).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED));
        // Disabled accounts may not sponsor (profile throws act011 for them).
        accounts.profile(id);
        return id;
    }

    private UUID optionalBearer(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        return tokens.verify(header.substring(7).trim()).orElse(null);
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
}
