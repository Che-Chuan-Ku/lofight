package net.daywar.account.sponsor;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single place that credits a sponsorship (a paid AIO order or a matched streamer-link donation): cumulative total
 * and the PAID state change happen in the caller's transaction. No coins anywhere. Callers must hold the order row lock (lock order: sponsor_orders row, then
 * accounts row), must have verified the notification / query result and checked the order is not already PAID.
 */
@Service
public class SponsorCreditService {

    private static final Logger log = LoggerFactory.getLogger(SponsorCreditService.class);

    private final SponsorOrderRepository orders;
    private final SponsorProperties sponsorProperties;

    public SponsorCreditService(SponsorOrderRepository orders, SponsorProperties sponsorProperties) {
        this.orders = orders;
        this.sponsorProperties = sponsorProperties;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void credit(SponsorOrder lockedOrder, Instant now) {
        // Atomic add (never a whole-row write of a possibly stale account).
        int total = orders.addSponsorship(lockedOrder.getAccountId(), lockedOrder.getAmountTwd(), now);
        lockedOrder.markPaid(now);
        orders.save(lockedOrder);
        log.info("sponsor_credited account={} merchantTradeNo={} amountTwd={} paymentType={} sponsoredTotalTwd={} "
                        + "sponsorTier={}", lockedOrder.getAccountId(), lockedOrder.getMerchantTradeNo(),
                lockedOrder.getAmountTwd(), lockedOrder.getPaymentType(), total, sponsorProperties.tierOf(total));
    }

    /**
     * Streamer-link donation (DONATE mode): the same atomic cumulative add as an AIO order. The caller has inserted the
     * donation row first (its unique trade_no stops a second credit) in the same transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int creditDonation(UUID accountId, int amountTwd, String tradeNo, Instant now) {
        int total = orders.addSponsorship(accountId, amountTwd, now);
        log.info("sponsor_credited account={} donationTradeNo={} amountTwd={} sponsoredTotalTwd={} sponsorTier={}",
                accountId, tradeNo, amountTwd, total, sponsorProperties.tierOf(total));
        return total;
    }
}
