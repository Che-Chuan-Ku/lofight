-- Sponsorship (2026-12-15, moved here from DAYWAR ver.S): ECPay AIO orders bound to a platform account.
-- payment_status: CREATED, AWAITING_PAYMENT (ATM number issued), PAID, FAILED, EXPIRED.
-- amount_twd is fixed by the server at creation and is the only value ever credited; notification values are only
-- compared against it. Sponsoring pays no coins anywhere.

CREATE TABLE sponsor_orders (
    id                  bigserial      PRIMARY KEY,
    -- Money records are never deleted: no ON DELETE CASCADE.
    account_id          uuid           NOT NULL REFERENCES accounts (id),
    merchant_trade_no   varchar(20)    NOT NULL,
    plan_id             varchar(16)    NOT NULL,
    amount_twd          integer        NOT NULL CHECK (amount_twd >= 10),
    payment_status      varchar(16)    NOT NULL DEFAULT 'CREATED',
    ecpay_env           varchar(8)     NOT NULL,
    merchant_id         varchar(10)    NOT NULL,
    trade_no            varchar(20)    NULL,
    payment_type        varchar(50)    NULL,
    rtn_code            integer        NULL,
    rtn_msg             varchar(200)   NULL,
    trade_amt           integer        NULL,
    charge_fee          numeric(10, 2) NULL,
    is_simulated        boolean        NOT NULL DEFAULT false,
    failure_reason      varchar(32)    NULL,
    atm_bank_code       varchar(3)     NULL,
    atm_v_account       varchar(16)    NULL,
    payment_expire_at   timestamptz    NULL,
    paid_at             timestamptz    NULL,
    last_queried_at     timestamptz    NULL,
    last_notify_payload text           NULL,
    notify_count        integer        NOT NULL DEFAULT 0,
    created_at          timestamptz    NOT NULL DEFAULT now(),
    updated_at          timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT ck_sponsor_orders_status
        CHECK (payment_status IN ('CREATED', 'AWAITING_PAYMENT', 'PAID', 'FAILED', 'EXPIRED'))
);
CREATE UNIQUE INDEX uk_sponsor_orders_merchant_trade_no ON sponsor_orders (merchant_trade_no);
CREATE INDEX idx_sponsor_orders_account_created ON sponsor_orders (account_id, created_at);
CREATE INDEX idx_sponsor_orders_status_created ON sponsor_orders (payment_status, created_at);

-- Cumulative paid TWD: incremented in the crediting transaction only, never decreased by code (refunds and
-- chargebacks are handled by hand and do not lower it). The tier is derived: 0 = none, 1 = total > 0,
-- 2 = total >= sponsor.tier2-min-twd (200). Games read the tier from the access token claim "sponsorTier".
ALTER TABLE accounts ADD COLUMN sponsored_total_twd integer NOT NULL DEFAULT 0
    CONSTRAINT ck_accounts_sponsored_total CHECK (sponsored_total_twd >= 0);
ALTER TABLE accounts ADD COLUMN first_sponsored_at timestamptz NULL;
