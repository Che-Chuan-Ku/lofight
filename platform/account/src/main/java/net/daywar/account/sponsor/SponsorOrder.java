package net.daywar.account.sponsor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One ECPay AIO sponsor order (one MerchantTradeNo), bound to a platform account. amountTwd is fixed by the server at
 * creation and is the only value ever credited; notification values are only compared against it. Ported from DAYWAR
 * ver.S PaymentOrder: the state changes are the same, persistence is plain JDBC (SponsorOrderRepository.save).
 */
public class SponsorOrder {

    /** failure_reason values that need manual handling: later notifications never turn these into PAID. */
    public static final String AMOUNT_MISMATCH = "AMOUNT_MISMATCH";
    public static final String ACCOUNT_MISMATCH = "ACCOUNT_MISMATCH";
    public static final String MERCHANT_MISMATCH = "MERCHANT_MISMATCH";
    public static final String SIMULATED_IN_PROD = "SIMULATED_IN_PROD";
    public static final String NOT_ESTABLISHED = "NOT_ESTABLISHED";
    public static final String RTN_CODE_PREFIX = "RTN_CODE_";

    public enum Status {
        CREATED, AWAITING_PAYMENT, PAID, FAILED, EXPIRED
    }

    private final long id;
    private final UUID accountId;
    private final String merchantTradeNo;
    private final String planId;
    private final int amountTwd;
    private final String ecpayEnv;
    private final String merchantId;
    private final Instant createdAt;
    private Status paymentStatus;
    private String tradeNo;
    private String paymentType;
    private Integer rtnCode;
    private String rtnMsg;
    private Integer tradeAmt;
    private BigDecimal chargeFee;
    private boolean simulated;
    private String failureReason;
    private String atmBankCode;
    private String atmVAccount;
    private Instant paymentExpireAt;
    private Instant paidAt;
    private Instant lastQueriedAt;
    private String lastNotifyPayload;
    private int notifyCount;
    private Instant updatedAt;

    @SuppressWarnings("java:S107")
    SponsorOrder(long id, UUID accountId, String merchantTradeNo, String planId, int amountTwd, String ecpayEnv,
                 String merchantId, Instant createdAt, Status paymentStatus, String tradeNo, String paymentType,
                 Integer rtnCode, String rtnMsg, Integer tradeAmt, BigDecimal chargeFee, boolean simulated,
                 String failureReason, String atmBankCode, String atmVAccount, Instant paymentExpireAt, Instant paidAt,
                 Instant lastQueriedAt, String lastNotifyPayload, int notifyCount, Instant updatedAt) {
        this.id = id;
        this.accountId = accountId;
        this.merchantTradeNo = merchantTradeNo;
        this.planId = planId;
        this.amountTwd = amountTwd;
        this.ecpayEnv = ecpayEnv;
        this.merchantId = merchantId;
        this.createdAt = createdAt;
        this.paymentStatus = paymentStatus;
        this.tradeNo = tradeNo;
        this.paymentType = paymentType;
        this.rtnCode = rtnCode;
        this.rtnMsg = rtnMsg;
        this.tradeAmt = tradeAmt;
        this.chargeFee = chargeFee;
        this.simulated = simulated;
        this.failureReason = failureReason;
        this.atmBankCode = atmBankCode;
        this.atmVAccount = atmVAccount;
        this.paymentExpireAt = paymentExpireAt;
        this.paidAt = paidAt;
        this.lastQueriedAt = lastQueriedAt;
        this.lastNotifyPayload = lastNotifyPayload;
        this.notifyCount = notifyCount;
        this.updatedAt = updatedAt;
    }

    /** Records one received notification (also resends) and the payment fields it carried. */
    public void recordNotification(String payloadWithoutMac, String tradeNo, String paymentType, Integer rtnCode,
                                   String rtnMsg, Integer tradeAmt, BigDecimal chargeFee, Instant now) {
        this.notifyCount++;
        this.lastNotifyPayload = payloadWithoutMac;
        this.tradeNo = truncate(tradeNo, 20);
        this.paymentType = truncate(paymentType, 50);
        this.rtnCode = rtnCode;
        this.rtnMsg = truncate(rtnMsg, 200);
        this.tradeAmt = tradeAmt;
        this.chargeFee = chargeFee;
        this.updatedAt = now;
    }

    /**
     * Payment fields from a verified QueryTradeInfo answer (compensation path). Not a notification: the counter and the
     * notify payload stay as they are, and QueryTradeInfo carries no RtnCode / RtnMsg.
     */
    public void recordQueryResult(String tradeNo, String paymentType, Integer tradeAmt, BigDecimal chargeFee, Instant now) {
        this.tradeNo = truncate(tradeNo, 20);
        this.paymentType = truncate(paymentType, 50);
        this.tradeAmt = tradeAmt;
        this.chargeFee = chargeFee;
        this.updatedAt = now;
    }

    /** A genuine notification for an already PAID order: only the counter moves, payment fields stay as credited. */
    public void recordResendOfPaid(Instant now) {
        this.notifyCount++;
        this.updatedAt = now;
    }

    public void markSimulated(Instant now) {
        this.simulated = true;
        this.updatedAt = now;
    }

    public void markAwaitingPayment(String bankCode, String vAccount, Instant expireAt, Instant now) {
        this.paymentStatus = Status.AWAITING_PAYMENT;
        this.atmBankCode = truncate(bankCode, 3);
        this.atmVAccount = truncate(vAccount, 16);
        this.paymentExpireAt = expireAt;
        this.updatedAt = now;
    }

    public void markFailed(String reason, Instant now) {
        this.paymentStatus = Status.FAILED;
        this.failureReason = truncate(reason, 32);
        this.updatedAt = now;
    }

    public void markExpired(Instant now) {
        this.paymentStatus = Status.EXPIRED;
        this.updatedAt = now;
    }

    public void markPaid(Instant now) {
        this.paymentStatus = Status.PAID;
        this.paidAt = now;
        this.failureReason = null;
        this.updatedAt = now;
    }

    public void markQueried(Instant now) {
        this.lastQueriedAt = now;
        this.updatedAt = now;
    }

    /** True when the order was failed for a reason a person must look at (never auto-recovered by a notification). */
    public boolean isManualFailure() {
        return paymentStatus == Status.FAILED && failureReason != null
                && !failureReason.startsWith(RTN_CODE_PREFIX) && !NOT_ESTABLISHED.equals(failureReason);
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    public long getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getMerchantTradeNo() {
        return merchantTradeNo;
    }

    public String getPlanId() {
        return planId;
    }

    public int getAmountTwd() {
        return amountTwd;
    }

    public String getEcpayEnv() {
        return ecpayEnv;
    }

    public String getMerchantId() {
        return merchantId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Status getPaymentStatus() {
        return paymentStatus;
    }

    public String getTradeNo() {
        return tradeNo;
    }

    public String getPaymentType() {
        return paymentType;
    }

    public Integer getRtnCode() {
        return rtnCode;
    }

    public String getRtnMsg() {
        return rtnMsg;
    }

    public Integer getTradeAmt() {
        return tradeAmt;
    }

    public BigDecimal getChargeFee() {
        return chargeFee;
    }

    public boolean isSimulated() {
        return simulated;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getAtmBankCode() {
        return atmBankCode;
    }

    public String getAtmVAccount() {
        return atmVAccount;
    }

    public Instant getPaymentExpireAt() {
        return paymentExpireAt;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public Instant getLastQueriedAt() {
        return lastQueriedAt;
    }

    public String getLastNotifyPayload() {
        return lastNotifyPayload;
    }

    public int getNotifyCount() {
        return notifyCount;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
