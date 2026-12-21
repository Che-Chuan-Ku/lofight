package net.daywar.account.sponsor;

import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * ECPay settings (ported from DAYWAR ver.S). Sponsorship is open only when a merchant id is configured. Two modes:
 * AIO (preset plans, order created here) and DONATE (ECPAY_DONATE_URL set: the sponsor page opens the ECPay streamer
 * payment link and the notification is matched to an account by the patron name). Credentials come from environment variables only; this class deliberately has no toString so they
 * can never reach a log line.
 */
@ConfigurationProperties(prefix = "ecpay")
public class EcpayProperties implements InitializingBean {

    /** Public ECPay test merchant (https://developers.ecpay.com.tw/2856/): must never be used with env=prod (D50). */
    public static final String PUBLIC_TEST_MERCHANT_ID = "3002607";
    public static final String PUBLIC_TEST_HASH_KEY = "pwFHCqoQZGmho4w6";
    public static final String PUBLIC_TEST_HASH_IV = "EkRm7iFT261dpevs";
    /** Hosts the streamer payment link may live on (same allow-list as the sponsor page). */
    public static final Set<String> DONATE_HOSTS = Set.of("p.ecpay.com.tw", "payment.ecpay.com.tw");

    /** No default on purpose: a missing ECPAY_ENV must fail startup instead of silently meaning stage. */
    private String env;
    private String merchantId = "";
    private String hashKey = "";
    private String hashIv = "";
    /**
     * Explicit opt-in (ECPAY_ALLOW_TEST_MERCHANT=true) required to run with the public test merchant / test keys; also
     * the only way SimulatePaid=1 notifications are honoured. Default false.
     */
    private boolean allowTestMerchant;
    private String publicBaseUrl = "https://daywar.net";
    private Map<String, String> baseUrls = new HashMap<>();
    private String aioPath = "/Cashier/AioCheckOut/V5";
    private String queryPath = "/Cashier/QueryTradeInfo/V5";
    private String ignorePayment = "Credit#ApplePay#CVS#BARCODE#BNPL#WeiXin";
    /**
     * ECPay streamer payment link (ECPAY_DONATE_URL). Non-empty = donation mode: the sponsor page opens this link and AIO
     * order creation is refused. Notifications still need merchant id and keys (decryption / CheckMacValue).
     */
    private String donateUrl = "";
    private int atmExpireDays = 1;
    private boolean orderResultEnabled = true;
    private Duration queryMinInterval = Duration.ofMinutes(10);
    private Duration queryTimeout = Duration.ofSeconds(10);
    /** ECPay answers HTTP 403 when queried too fast and asks to wait 30 minutes (https://developers.ecpay.com.tw/2890/). */
    private Duration queryForbiddenBackoff = Duration.ofMinutes(30);

    public boolean isEnabled() {
        return merchantId != null && !merchantId.isBlank();
    }

    public boolean usesPublicTestCredentials() {
        return PUBLIC_TEST_MERCHANT_ID.equals(merchantId) || PUBLIC_TEST_HASH_KEY.equals(hashKey)
                || PUBLIC_TEST_HASH_IV.equals(hashIv);
    }

    /**
     * SimulatePaid=1 (vendor back-office "simulate payment", no real money) is honoured only on stage with the explicit
     * test-merchant opt-in.
     */
    public boolean acceptsSimulatedPayments() {
        return allowTestMerchant && !isProd();
    }

    public boolean isDonateMode() {
        return donateUrl != null && !donateUrl.isBlank();
    }

    public boolean isProd() {
        return "prod".equals(env);
    }

    public String baseUrl() {
        return baseUrls.get(env);
    }

    /**
     * Fails startup on unsafe combinations: bad env, merchant without keys, the public test merchant in prod, non-https
     * public base URL in prod.
     */
    @Override
    public void afterPropertiesSet() {
        validate();
    }

    public void validate() {
        if (!"stage".equals(env) && !"prod".equals(env)) {
            throw new IllegalStateException("ecpay.env (ECPAY_ENV) must be set to 'stage' or 'prod'");
        }
        if (isEnabled()) {
            if (hashKey == null || hashKey.isBlank() || hashIv == null || hashIv.isBlank()) {
                throw new IllegalStateException("ecpay.hash-key and ecpay.hash-iv are required when merchant-id is set");
            }
            if (isProd() && usesPublicTestCredentials()) {
                throw new IllegalStateException("The public ECPay test merchant/keys must not be used with ecpay.env=prod");
            }
            if (usesPublicTestCredentials() && !allowTestMerchant) {
                throw new IllegalStateException("The public ECPay test merchant/keys require "
                        + "ECPAY_ALLOW_TEST_MERCHANT=true (never set it on the production site)");
            }
            if (baseUrl() == null || baseUrl().isBlank()) {
                throw new IllegalStateException("ecpay.base-urls." + env + " is required");
            }
        }
        if (isDonateMode()) {
            if (!isEnabled()) {
                throw new IllegalStateException("ecpay.donate-url (ECPAY_DONATE_URL) requires ecpay.merchant-id, "
                        + "hash-key and hash-iv (needed to verify and decrypt notifications)");
            }
            URI uri;
            try {
                uri = URI.create(donateUrl.trim());
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("ecpay.donate-url is not a valid URL");
            }
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getPort() != -1 || !DONATE_HOSTS.contains(uri.getHost())) {
                throw new IllegalStateException("ecpay.donate-url must be an https URL on p.ecpay.com.tw or "
                        + "payment.ecpay.com.tw");
            }
            donateUrl = donateUrl.trim();
        }
        if (publicBaseUrl == null || !(publicBaseUrl.startsWith("https://")
                || (!isProd() && publicBaseUrl.startsWith("http://")))) {
            throw new IllegalStateException("ecpay.public-base-url must start with https:// (http:// only for stage)");
        }
        try {
            URI.create(publicBaseUrl);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("ecpay.public-base-url is not a valid URL");
        }
        if (publicBaseUrl.endsWith("/")) {
            publicBaseUrl = publicBaseUrl.substring(0, publicBaseUrl.length() - 1);
        }
        if (atmExpireDays < 1 || atmExpireDays > 60) {
            throw new IllegalStateException("ecpay.atm-expire-days must be within 1..60");
        }
        // ECPay forbids selling game virtual items through convenience-store code / barcode (spec 4.7, DEC-5), so an
        // override of the ignore list (ECPAY_IGNORE_PAYMENT) must keep both out.
        Set<String> ignored = Set.of(ignorePayment == null ? new String[0] : ignorePayment.split("#"));
        if (!ignored.contains("CVS") || !ignored.contains("BARCODE")) {
            throw new IllegalStateException("ecpay.ignore-payment (ECPAY_IGNORE_PAYMENT) must always include CVS and BARCODE");
        }
    }

    /** Merchant id masked for logs: only the last 3 characters. */
    public String maskedMerchantId() {
        if (merchantId == null || merchantId.length() <= 3) {
            return "***";
        }
        return "***" + merchantId.substring(merchantId.length() - 3);
    }

    public boolean isAllowTestMerchant() {
        return allowTestMerchant;
    }

    public void setAllowTestMerchant(boolean allowTestMerchant) {
        this.allowTestMerchant = allowTestMerchant;
    }

    public Duration getQueryForbiddenBackoff() {
        return queryForbiddenBackoff;
    }

    public void setQueryForbiddenBackoff(Duration queryForbiddenBackoff) {
        this.queryForbiddenBackoff = queryForbiddenBackoff;
    }

    public String getEnv() {
        return env;
    }

    public void setEnv(String env) {
        this.env = env;
    }

    public String getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(String merchantId) {
        this.merchantId = merchantId;
    }

    public String getHashKey() {
        return hashKey;
    }

    public void setHashKey(String hashKey) {
        this.hashKey = hashKey;
    }

    public String getHashIv() {
        return hashIv;
    }

    public void setHashIv(String hashIv) {
        this.hashIv = hashIv;
    }

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public Map<String, String> getBaseUrls() {
        return baseUrls;
    }

    public void setBaseUrls(Map<String, String> baseUrls) {
        this.baseUrls = baseUrls;
    }

    public String getAioPath() {
        return aioPath;
    }

    public void setAioPath(String aioPath) {
        this.aioPath = aioPath;
    }

    public String getQueryPath() {
        return queryPath;
    }

    public void setQueryPath(String queryPath) {
        this.queryPath = queryPath;
    }

    public String getDonateUrl() {
        return donateUrl;
    }

    public void setDonateUrl(String donateUrl) {
        this.donateUrl = donateUrl == null ? "" : donateUrl;
    }

    public String getIgnorePayment() {
        return ignorePayment;
    }

    public void setIgnorePayment(String ignorePayment) {
        this.ignorePayment = ignorePayment;
    }

    public int getAtmExpireDays() {
        return atmExpireDays;
    }

    public void setAtmExpireDays(int atmExpireDays) {
        this.atmExpireDays = atmExpireDays;
    }

    public boolean isOrderResultEnabled() {
        return orderResultEnabled;
    }

    public void setOrderResultEnabled(boolean orderResultEnabled) {
        this.orderResultEnabled = orderResultEnabled;
    }

    public Duration getQueryMinInterval() {
        return queryMinInterval;
    }

    public void setQueryMinInterval(Duration queryMinInterval) {
        this.queryMinInterval = queryMinInterval;
    }

    public Duration getQueryTimeout() {
        return queryTimeout;
    }

    public void setQueryTimeout(Duration queryTimeout) {
        this.queryTimeout = queryTimeout;
    }
}
