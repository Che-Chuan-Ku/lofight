-- Manual credit of ONE streamer-link donation (table donations, migration V4) to ONE platform account.
--
-- When: a donation was stored but not credited automatically (match_status UNMATCHED, AMBIGUOUS, DEFAULT_NAME or
-- ERROR) and the sponsor has shown you who they are (e.g. contacted you with the ECPay trade number, the time and the
-- amount). Never for SIMULATED (no real money) or INVALID rows (investigate those first), never twice.
--
-- What it does, in one transaction: marks the donation as credited to the account (credited_at, credit_source =
-- 'MANUAL', account_id) and adds its amount to accounts.sponsored_total_twd (first_sponsored_at set if empty), the
-- same atomic add the service uses. match_status is left as it was (it records how the notification arrived). The tier
-- is not stored anywhere: it is derived from the total by the service (sponsor.tier2-min-twd in application.yml), so
-- nothing here depends on the threshold. The player sees the frame after their next token renewal (at most the access
-- token lifetime, or at once on the next page load / sign-in).
--
-- How (psql against the account database; never paste values into this file, pass them as variables):
--   1) find the donation:
--        SELECT id, created_at, trade_no, amount_twd, patron_name, match_status, credited_at
--          FROM donations WHERE credited_at IS NULL ORDER BY created_at DESC LIMIT 20;
--   2) find the account (by its current nickname, or by id):
--        SELECT id, nickname, status, sponsored_total_twd FROM accounts WHERE nickname = '<nickname>';
--   3) run this file:
--        psql "$DB" -v donation_id=<id> -v account_id=<uuid> -f manual-credit-donation.sql
--      It prints the donation and the account, credits, and COMMITs only when exactly one donation row and exactly one
--      active account row were changed; otherwise it ROLLBACKs and changes nothing.

\set ON_ERROR_STOP on

BEGIN;

SELECT id, trade_no, amount_twd, patron_name, match_status, credited_at, account_id
  FROM donations WHERE id = :donation_id FOR UPDATE;
SELECT id, nickname, status, sponsored_total_twd, first_sponsored_at
  FROM accounts WHERE id = :'account_id'::uuid FOR UPDATE;

WITH d AS (
    UPDATE donations
       SET account_id = :'account_id'::uuid, credited_at = now(), credit_source = 'MANUAL', updated_at = now()
     WHERE id = :donation_id
       AND credited_at IS NULL
       AND match_status IN ('UNMATCHED', 'AMBIGUOUS', 'DEFAULT_NAME', 'ERROR')
       AND amount_twd > 0
       AND EXISTS (SELECT 1 FROM accounts WHERE id = :'account_id'::uuid AND status = 'active')
    RETURNING amount_twd
), a AS (
    UPDATE accounts
       SET sponsored_total_twd = sponsored_total_twd + d.amount_twd,
           first_sponsored_at = COALESCE(first_sponsored_at, now())
      FROM d
     WHERE accounts.id = :'account_id'::uuid
    RETURNING accounts.sponsored_total_twd
)
SELECT (SELECT count(*) FROM d) = 1 AND (SELECT count(*) FROM a) = 1 AS credited,
       (SELECT sponsored_total_twd FROM a) AS new_total
\gset

\if :credited
    COMMIT;
    \echo 'credited; new sponsored_total_twd =' :new_total
\else
    ROLLBACK;
    \echo 'NOT credited (already credited, wrong status, SIMULATED / INVALID row, inactive or unknown account): nothing changed'
\endif
