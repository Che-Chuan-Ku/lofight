-- SSO phase 2 (2026-12): players sign in with the platform account service; a player row is bound to one platform
-- account (account_id = the token's "sub"). The internal bigint id and every foreign key stay unchanged.
ALTER TABLE players ADD COLUMN account_id uuid NULL;
ALTER TABLE players ADD CONSTRAINT uk_players_account_id UNIQUE (account_id);

-- Reset approved by the site owner: every existing player (guests and members of the former game login) has no
-- platform account, so they and their data are removed. Players referenced by a payment order or a donation are KEPT
-- (money records are never deleted); they stay without account_id and can no longer sign in.
CREATE TEMP TABLE v7_removed_players ON COMMIT DROP AS
SELECT p.id
FROM players p
WHERE p.account_id IS NULL
  AND NOT EXISTS (SELECT 1 FROM payment_orders o WHERE o.player_id = p.id)
  AND NOT EXISTS (SELECT 1 FROM donations d WHERE d.player_id = p.id);

-- References from kept rows to removed players are cleared first (merge history only).
UPDATE players SET merged_into_player_id = NULL
WHERE merged_into_player_id IN (SELECT id FROM v7_removed_players)
  AND id NOT IN (SELECT id FROM v7_removed_players);
UPDATE coin_ledger_entries SET merged_from_player_id = NULL
WHERE merged_from_player_id IN (SELECT id FROM v7_removed_players)
  AND player_id NOT IN (SELECT id FROM v7_removed_players);

-- Former game sessions are dead after the switch: every refresh token goes, not only those of removed players.
UPDATE refresh_tokens SET replaced_by_token_id = NULL WHERE replaced_by_token_id IS NOT NULL;
DELETE FROM refresh_tokens;
DELETE FROM player_identities WHERE player_id IN (SELECT id FROM v7_removed_players);

DELETE FROM coin_ledger_entries WHERE player_id IN (SELECT id FROM v7_removed_players);
DELETE FROM leaderboard_entries WHERE player_id IN (SELECT id FROM v7_removed_players);
DELETE FROM run_boss_kills
WHERE run_id IN (SELECT r.id FROM runs r WHERE r.player_id IN (SELECT id FROM v7_removed_players));
DELETE FROM runs WHERE player_id IN (SELECT id FROM v7_removed_players);
DELETE FROM buff_inventories WHERE player_id IN (SELECT id FROM v7_removed_players);
DELETE FROM player_events WHERE player_id IN (SELECT id FROM v7_removed_players);
DELETE FROM wallets WHERE player_id IN (SELECT id FROM v7_removed_players);
-- Self references among removed players (merged guests) must not block the delete.
UPDATE players SET merged_into_player_id = NULL WHERE id IN (SELECT id FROM v7_removed_players);
DELETE FROM players WHERE id IN (SELECT id FROM v7_removed_players);
