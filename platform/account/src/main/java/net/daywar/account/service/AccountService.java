package net.daywar.account.service;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import net.daywar.account.config.AccountProperties;
import net.daywar.account.google.GoogleTokenClient;
import net.daywar.account.google.GoogleTokenClient.GoogleClaims;
import net.daywar.account.repo.AccountRepository;
import net.daywar.account.repo.AccountRepository.Account;
import net.daywar.account.security.TokenService;
import net.daywar.account.sponsor.SponsorProperties;
import net.daywar.account.web.ApiException;
import net.daywar.account.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registration, password and Google sign-in, profile. Logs carry account ids only: never an email address, a
 * password or a token.
 */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    public static final int PASSWORD_MIN = 8;
    public static final int PASSWORD_MAX = 72;
    public static final int NICKNAME_MAX = 12;
    private static final int EMAIL_MAX = 254;
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Set<String> GOOGLE_ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccountRepository accounts;
    private final RefreshTokenService refreshTokens;
    private final TokenService tokens;
    private final AbuseGuard guard;
    private final GoogleTokenClient google;
    private final AccountProperties properties;
    private final Clock clock;
    private final SponsorProperties sponsor;
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);
    /** Compared against when the email is unknown, so both cases cost one bcrypt check. */
    private final String dummyHash;

    public AccountService(AccountRepository accounts, RefreshTokenService refreshTokens, TokenService tokens,
                          AbuseGuard guard, GoogleTokenClient google, AccountProperties properties, Clock clock,
                          SponsorProperties sponsor) {
        this.accounts = accounts;
        this.refreshTokens = refreshTokens;
        this.tokens = tokens;
        this.guard = guard;
        this.google = google;
        this.properties = properties;
        this.clock = clock;
        this.sponsor = sponsor;
        this.dummyHash = bcrypt.encode(UUID.randomUUID().toString());
    }

    /**
     * Public view of an account: never includes the email address. sponsorTier is the derived level (0 / 1 / 2), the
     * same value as the access token claim; the cumulative amount is only shown by GET /sponsor.
     */
    public record Profile(UUID id, String nickname, List<String> loginMethods, int sponsorTier) {

        static Profile of(Account a, int sponsorTier) {
            List<String> methods = new ArrayList<>();
            if (a.passwordHash() != null) {
                methods.add("password");
            }
            if (a.googleSub() != null) {
                methods.add("google");
            }
            return new Profile(a.id(), a.nickname(), methods, sponsorTier);
        }
    }

    public record Session(Profile account, TokenService.AccessToken accessToken, String refreshToken) {
    }

    @Transactional
    public Session register(String rawEmail, String password, String ip) {
        guard.checkRegister(ip);
        String email = normalizeEmail(rawEmail);
        validatePassword(password);
        if (accounts.findByEmail(email).isPresent()) {
            throw new ApiException(ErrorCode.EMAIL_TAKEN);
        }
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        try {
            accounts.insertPasswordAccount(id, email, bcrypt.encode(password), defaultNickname(), now);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(ErrorCode.EMAIL_TAKEN);
        }
        log.info("account_registered account={} method=password", id);
        return openSession(accounts.findById(id).orElseThrow());
    }

    public Session loginWithPassword(String rawEmail, String password, String ip) {
        guard.checkLogin(ip);
        String email = normalizeEmailLenient(rawEmail);
        if (email == null || password == null || password.isEmpty()) {
            throw new ApiException(ErrorCode.BAD_CREDENTIALS);
        }
        guard.checkNotLocked(email);
        Optional<Account> found = accounts.findByEmail(email);
        String hash = found.map(Account::passwordHash).orElse(null);
        // Over-long input can never match (registration caps it), and bcrypt must not see more than 72 bytes.
        boolean usable = password.getBytes(StandardCharsets.UTF_8).length <= PASSWORD_MAX;
        boolean ok = bcrypt.matches(usable ? password : "", hash != null ? hash : dummyHash)
                && usable && hash != null && found.get().active();
        if (!ok) {
            guard.recordFailure(email);
            log.info("login_failed method=password known={}", found.isPresent());
            throw new ApiException(ErrorCode.BAD_CREDENTIALS);
        }
        guard.recordSuccess(email);
        Account account = found.get();
        accounts.touchLogin(account.id(), clock.instant());
        log.info("login_ok account={} method=password", account.id());
        return openSession(account);
    }

    @Transactional
    public Session loginWithGoogle(String idToken, String ip) {
        guard.checkLogin(ip);
        AccountProperties.Google config = properties.google();
        if (!config.enabled()) {
            throw new ApiException(ErrorCode.GOOGLE_UNAVAILABLE);
        }
        if (idToken == null || idToken.isBlank() || idToken.length() > 4096) {
            throw new ApiException(ErrorCode.GOOGLE_REJECTED);
        }
        GoogleClaims claims = google.fetch(idToken).orElseThrow(() -> reject("tokeninfo"));
        if (!config.clientId().equals(claims.aud())) {
            throw reject("aud");
        }
        if (!GOOGLE_ISSUERS.contains(claims.iss())) {
            throw reject("iss");
        }
        if (!claims.emailVerified()) {
            throw reject("email_unverified");
        }
        if (claims.sub() == null || claims.sub().isBlank()) {
            throw reject("sub");
        }
        String email = normalizeEmailLenient(claims.email());
        if (email == null) {
            throw reject("email");
        }
        Instant now = clock.instant();

        Optional<Account> bySub = accounts.findByGoogleSub(claims.sub());
        if (bySub.isPresent()) {
            Account account = bySub.get();
            if (!account.active()) {
                throw reject("inactive");
            }
            accounts.touchLogin(account.id(), now);
            log.info("login_ok account={} method=google", account.id());
            return openSession(account);
        }

        Optional<Account> byEmail = accounts.findByEmail(email);
        if (byEmail.isPresent()) {
            Account account = accounts.lockById(byEmail.get().id()).orElseThrow();
            if (account.googleSub() != null || !account.active()) {
                // Bound to a different Google account (or disabled): never re-bind silently.
                log.warn("google_login_conflict account={}", account.id());
                throw new ApiException(ErrorCode.ACCOUNT_CONFLICT);
            }
            // Password accounts are unverified (no email verification exists): the verified Google owner of the
            // address takes the account over; the old password and every open session stop working.
            accounts.takeOverWithGoogle(account.id(), claims.sub(), now);
            refreshTokens.revokeAll(account.id());
            guard.recordSuccess(email);
            log.info("account_taken_over account={} method=google", account.id());
            return openSession(accounts.findById(account.id()).orElseThrow());
        }

        UUID id = UUID.randomUUID();
        try {
            accounts.insertGoogleAccount(id, email, claims.sub(), defaultNickname(), now);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(ErrorCode.ACCOUNT_CONFLICT);
        }
        log.info("account_registered account={} method=google", id);
        return openSession(accounts.findById(id).orElseThrow());
    }

    /** Refresh: rotates the cookie token and issues a new access token. */
    public Session refresh(String rawRefreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokens.rotate(rawRefreshToken)
                .orElseThrow(() -> new ApiException(ErrorCode.SESSION_INVALID));
        Account account = accounts.findById(rotation.accountId())
                .filter(Account::active)
                .orElseThrow(() -> new ApiException(ErrorCode.SESSION_INVALID));
        return new Session(profileOf(account), issue(account), rotation.token());
    }

    public void logout(String rawRefreshToken) {
        refreshTokens.revokeFamilyOf(rawRefreshToken);
    }

    public Profile profile(UUID accountId) {
        return profileOf(activeAccount(accountId));
    }

    @Transactional
    public Session updateNickname(UUID accountId, String rawNickname) {
        Account account = activeAccount(accountId);
        String nickname = validateNickname(rawNickname, bannedNicknameWords());
        accounts.updateNickname(account.id(), nickname);
        Account updated = accounts.findById(account.id()).orElseThrow();
        // New access token so the nickname claim follows the change; the refresh cookie is left alone.
        return new Session(profileOf(updated), issue(updated), null);
    }

    private Profile profileOf(Account account) {
        return Profile.of(account, sponsor.tierOf(account.sponsoredTotalTwd()));
    }

    /** Every access token carries the tier as of its issue time: a paid order shows up at the next refresh. */
    private TokenService.AccessToken issue(Account account) {
        return tokens.issue(account.id(), account.nickname(), sponsor.tierOf(account.sponsoredTotalTwd()));
    }

    private Account activeAccount(UUID accountId) {
        return accounts.findById(accountId)
                .filter(Account::active)
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED));
    }

    private Session openSession(Account account) {
        return new Session(profileOf(account), issue(account),
                refreshTokens.issue(account.id()));
    }

    private static ApiException reject(String reason) {
        log.info("login_failed method=google reason={}", reason);
        return new ApiException(ErrorCode.GOOGLE_REJECTED);
    }

    static String defaultNickname() {
        return "勇者" + String.format(Locale.ROOT, "%03d", RANDOM.nextInt(1000));
    }

    static String normalizeEmail(String raw) {
        String email = normalizeEmailLenient(raw);
        if (email == null) {
            throw new ApiException(ErrorCode.INVALID_EMAIL);
        }
        return email;
    }

    private static String normalizeEmailLenient(String raw) {
        if (raw == null) {
            return null;
        }
        String email = raw.strip().toLowerCase(Locale.ROOT);
        return email.length() <= EMAIL_MAX && EMAIL.matcher(email).matches() ? email : null;
    }

    static void validatePassword(String password) {
        // 8-72 characters; bcrypt reads at most 72 bytes, so longer UTF-8 encodings are refused instead of truncated.
        if (password == null) {
            throw new ApiException(ErrorCode.INVALID_PASSWORD);
        }
        int chars = password.codePointCount(0, password.length());
        if (chars < PASSWORD_MIN || chars > PASSWORD_MAX
                || password.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX) {
            throw new ApiException(ErrorCode.INVALID_PASSWORD);
        }
    }

    private List<String> bannedNicknameWords() {
        AccountProperties.Nickname n = properties.nickname();
        return n == null || n.bannedWords() == null ? List.of() : n.bannedWords();
    }

    /**
     * 1-12 characters after strip (act003); no control / format / look-alike space / private-use character and no
     * banned word (act015). Rules moved here from DAYWAR ver.S when the nickname became platform-wide (SSO phase 2).
     * Nicknames are not unique.
     */
    static String validateNickname(String raw, List<String> bannedWords) {
        if (raw == null) {
            throw new ApiException(ErrorCode.INVALID_NICKNAME);
        }
        String nickname = raw.strip();
        int length = nickname.codePointCount(0, nickname.length());
        if (length < 1 || length > NICKNAME_MAX) {
            throw new ApiException(ErrorCode.INVALID_NICKNAME);
        }
        if (hasIllegalCharacter(nickname)) {
            throw new ApiException(ErrorCode.NICKNAME_NOT_ALLOWED);
        }
        String folded = fold(nickname);
        for (String word : bannedWords) {
            if (word != null && !word.isBlank() && folded.contains(fold(word))) {
                throw new ApiException(ErrorCode.NICKNAME_NOT_ALLOWED);
            }
        }
        return nickname;
    }

    /** NFKC + lower case, so full-width or upper-case variants of a banned word still match. */
    private static String fold(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    /**
     * Control (Cc), format (Cf, incl. zero-width characters), line / paragraph separators, any space other than a
     * plain U+0020 (incl. U+00A0, U+3000), private-use and lone surrogate code points.
     */
    static boolean hasIllegalCharacter(String value) {
        return value.codePoints().anyMatch(cp -> {
            int type = Character.getType(cp);
            if (type == Character.SPACE_SEPARATOR) {
                return cp != ' ';
            }
            return type == Character.CONTROL || type == Character.FORMAT || type == Character.LINE_SEPARATOR
                    || type == Character.PARAGRAPH_SEPARATOR
                    || type == Character.PRIVATE_USE || type == Character.SURROGATE;
        });
    }
}
