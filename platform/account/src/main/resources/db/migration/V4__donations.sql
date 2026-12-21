-- Sponsorship through the ECPay streamer payment link (DONATE mode, 2026-12-16; ported from DAYWAR ver.S V5).
-- One row per verified, paid ECPay notification (or per verified-but-unusable one, see match_status), stored even when
-- no account was credited, so the owner can credit by hand later (platform/account/sql/manual-credit-donation.sql).
-- Idempotency anchor: the unique trade_no, so a resend or a concurrent duplicate can never be recorded (or credited)
-- twice. merchant_trade_no is NOT unique: a payment link may reuse it for different payments.
-- match_status (how the notification was classified on arrival; never rewritten):
--   MATCHED       patron name = the nickname of exactly one active account; credited automatically
--   UNMATCHED     no active account has that nickname (or the name was empty)
--   AMBIGUOUS     more than one active account has that nickname
--   DEFAULT_NAME  the name is a system default nickname ("勇者" + 3 digits), which identifies nobody
--   SIMULATED     back-office simulated payment (SimulatePaid=1) where it is not honoured (always in prod)
--   INVALID       verified but unusable: bad JSON, wrong inner merchant, missing fields, bad amount (see error_class)
--   ERROR         crediting failed unexpectedly (see error_class)
-- Comparison rule: NFKC, strip, lower-case on both sides (NicknameRules.normalize).
-- credited_at / credit_source say whether the amount reached accounts.sponsored_total_twd: AUTO (MATCHED) or MANUAL
-- (the manual-credit script). account_id is set only together with credited_at.

CREATE TABLE donations (
    id                bigserial      PRIMARY KEY,
    merchant_trade_no varchar(20)    NULL,
    trade_no          varchar(20)    NULL,
    amount_twd        integer        NULL,
    patron_name       varchar(100)   NULL,
    patron_note       varchar(200)   NULL,
    payment_type      varchar(50)    NULL,
    payment_date      varchar(32)    NULL,
    charge_fee        numeric(10, 2) NULL,
    simulate_paid     boolean        NOT NULL DEFAULT false,
    match_status      varchar(16)    NOT NULL,
    -- Money records are never deleted: no ON DELETE CASCADE.
    account_id        uuid           NULL REFERENCES accounts (id),
    credited_at       timestamptz    NULL,
    credit_source     varchar(8)     NULL,
    error_class       varchar(64)    NULL,
    -- Decrypted Data JSON (never the CheckMacValue).
    payload           text           NULL,
    created_at        timestamptz    NOT NULL DEFAULT now(),
    updated_at        timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT ck_donations_match_status
        CHECK (match_status IN ('MATCHED', 'UNMATCHED', 'AMBIGUOUS', 'DEFAULT_NAME', 'SIMULATED', 'INVALID', 'ERROR')),
    CONSTRAINT ck_donations_credit_source CHECK (credit_source IS NULL OR credit_source IN ('AUTO', 'MANUAL')),
    CONSTRAINT ck_donations_credited
        CHECK ((credited_at IS NULL AND account_id IS NULL AND credit_source IS NULL)
            OR (credited_at IS NOT NULL AND account_id IS NOT NULL AND credit_source IS NOT NULL)),
    CONSTRAINT ck_donations_matched_credited CHECK (match_status <> 'MATCHED' OR credit_source = 'AUTO')
);
CREATE UNIQUE INDEX uk_donations_trade_no ON donations (trade_no);
CREATE INDEX idx_donations_merchant_trade_no ON donations (merchant_trade_no);
CREATE INDEX idx_donations_match_status_created_at ON donations (match_status, created_at);
CREATE INDEX idx_donations_account ON donations (account_id) WHERE account_id IS NOT NULL;
