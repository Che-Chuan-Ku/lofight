package net.daywar.account.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.daywar.account.config.AccountProperties;
import net.daywar.account.web.ApiException;
import net.daywar.account.web.ErrorCode;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * In-memory abuse limits for a single instance (no email verification exists, so these are the only brakes):
 * registrations per IP, sign-in attempts per IP, and a temporary lock after consecutive wrong passwords for one email.
 * State is lost on restart, which only ever loosens the limits.
 */
@Component
public class AbuseGuard {

    /** Upper bound on tracked keys; beyond it the oldest state is dropped wholesale rather than growing forever. */
    private static final int MAX_KEYS = 200_000;

    private final AccountProperties.Limits limits;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    public AbuseGuard(AccountProperties properties, Clock clock) {
        this.limits = properties.limits();
        this.clock = clock;
    }

    private record Window(Instant start, int count) {
    }

    private record Failures(int count, Instant lastAt, Instant lockedUntil) {
    }

    public void checkRegister(String ip) {
        consume("register|" + ip, limits.registerPerIp(), limits.registerWindow());
    }

    public void checkLogin(String ip) {
        consume("login|" + ip, limits.loginPerIp(), limits.loginWindow());
    }

    /** Throws LOCKED while the email is locked. Applies to unknown emails too, so a lock reveals nothing. */
    public void checkNotLocked(String email) {
        Failures f = failures.get(email);
        Instant now = clock.instant();
        if (f != null && f.lockedUntil() != null && f.lockedUntil().isAfter(now)) {
            throw new ApiException(ErrorCode.LOCKED, Duration.between(now, f.lockedUntil()));
        }
    }

    public void recordFailure(String email) {
        guardSize(failures);
        Instant now = clock.instant();
        failures.compute(email, (k, f) -> {
            // A finished lock, or a streak idle for longer than the lock duration, starts a new streak.
            boolean fresh = f == null
                    || (f.lockedUntil() != null && !f.lockedUntil().isAfter(now))
                    || !f.lastAt().plus(limits.lockDuration()).isAfter(now);
            int count = fresh ? 1 : f.count() + 1;
            Instant lockedUntil = count >= limits.lockAfterFailures() ? now.plus(limits.lockDuration()) : null;
            return new Failures(count, now, lockedUntil);
        });
    }

    public void recordSuccess(String email) {
        failures.remove(email);
    }

    private void consume(String key, int limit, Duration window) {
        guardSize(windows);
        Instant now = clock.instant();
        Window w = windows.compute(key, (k, old) -> (old == null || !old.start().plus(window).isAfter(now))
                ? new Window(now, 1)
                : new Window(old.start(), old.count() + 1));
        if (w.count() > limit) {
            throw new ApiException(ErrorCode.RATE_LIMITED, Duration.between(now, w.start().plus(window)));
        }
    }

    private static void guardSize(Map<String, ?> map) {
        if (map.size() > MAX_KEYS) {
            map.clear();
        }
    }

    /** Drops expired windows and locks every few minutes. */
    @Scheduled(fixedDelay = 300_000)
    public void sweep() {
        Instant now = clock.instant();
        Duration longest = limits.registerWindow().compareTo(limits.loginWindow()) > 0
                ? limits.registerWindow() : limits.loginWindow();
        windows.entrySet().removeIf(e -> !e.getValue().start().plus(longest).isAfter(now));
        failures.entrySet().removeIf(e -> {
            Failures f = e.getValue();
            Instant until = f.lockedUntil() != null ? f.lockedUntil() : f.lastAt().plus(limits.lockDuration());
            return !until.isAfter(now);
        });
    }

    /** Test hook: forget every counter. */
    public void reset() {
        windows.clear();
        failures.clear();
    }
}
