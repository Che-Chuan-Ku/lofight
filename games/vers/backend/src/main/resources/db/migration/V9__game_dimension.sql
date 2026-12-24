-- A second game (DAYWAR ver.C) shares this backend. game: 0 = VERS (every existing row), 1 = VERC.
-- Coins are not shared between games: one wallet per (player, game), and each ledger row names its game.
ALTER TABLE runs ADD COLUMN game smallint NOT NULL DEFAULT 0;
ALTER TABLE wallets ADD COLUMN game smallint NOT NULL DEFAULT 0;
ALTER TABLE coin_ledger_entries ADD COLUMN game smallint NOT NULL DEFAULT 0;
ALTER TABLE leaderboard_entries ADD COLUMN game smallint NOT NULL DEFAULT 0;
-- ver.C ranks defeats by levels cleared, then by when the last one was cleared; both stay NULL for ver.S.
ALTER TABLE leaderboard_entries ADD COLUMN bosses_killed integer NULL;
ALTER TABLE leaderboard_entries ADD COLUMN last_kill_second integer NULL;

DROP INDEX uk_wallets_player_id;
CREATE UNIQUE INDEX uk_wallets_player_id_game ON wallets (player_id, game);
DROP INDEX uk_leaderboard_entries_board_version_tier_player_id;
CREATE UNIQUE INDEX uk_leaderboard_entries_game_board_version_tier_player_id
    ON leaderboard_entries (game, board_version, tier, player_id);
CREATE INDEX idx_coin_ledger_entries_player_id_game_created_at_id
    ON coin_ledger_entries (player_id, game, created_at, id);
