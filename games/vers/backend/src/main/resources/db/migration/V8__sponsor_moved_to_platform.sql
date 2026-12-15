-- CHANGE 2026-12-15: sponsorship moved to the platform account service (/api/acct/v1/sponsor...). This game no longer
-- creates ECPay orders or receives ECPay / streamer-donation callbacks; the sponsor tier (0 none, 1, 2) arrives as the
-- sponsorTier claim of the platform access token and is snapshotted on players.sponsor_tier (PlayerAccountService),
-- the same way as the nickname. ledger_source TOPUP (5) / event_kind TOPUP (4) stay valid codes so old rows still map.

-- Guard: production had no payment_orders, no donations and no sponsored total when this was written. If any such
-- record exists, abort the whole migration (Flyway runs it in one transaction) instead of destroying money records.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM payment_orders) THEN
        RAISE EXCEPTION 'V8 aborted: payment_orders has rows; migrate them to the platform before dropping';
    END IF;
    IF EXISTS (SELECT 1 FROM donations) THEN
        RAISE EXCEPTION 'V8 aborted: donations has rows; migrate them to the platform before dropping';
    END IF;
    IF EXISTS (SELECT 1 FROM players WHERE sponsored_total_twd > 0 OR first_sponsored_at IS NOT NULL) THEN
        RAISE EXCEPTION 'V8 aborted: players.sponsored_total_twd is non-zero for some player; migrate it first';
    END IF;
END
$$;

-- Snapshot of the platform token claim; only PlayerAccountService writes it.
ALTER TABLE players ADD COLUMN sponsor_tier smallint NOT NULL DEFAULT 0 CHECK (sponsor_tier BETWEEN 0 AND 2);

-- Dropping the column also drops its FK to payment_orders and the unique index uk_coin_ledger_entries_payment_order_id.
ALTER TABLE coin_ledger_entries DROP COLUMN payment_order_id;
DROP TABLE donations;
DROP TABLE payment_orders;
ALTER TABLE players DROP COLUMN sponsored_total_twd;
ALTER TABLE players DROP COLUMN first_sponsored_at;
