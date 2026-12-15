package net.daywar.account.sponsor;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single place that credits a paid sponsor order: cumulative total and the PAID state change happen in the
 * caller's transaction. No coins anywhere. Callers must hold the order row lock (lock order: sponsor_orders row, then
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
}
