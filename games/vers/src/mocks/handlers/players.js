// Players tag handlers (progress, wallet, ledger, buff inventory). The nickname belongs to the platform account (handlers/account.js).
import { route, ok, fail, badGame, authenticate, blank } from './util.js';
import { getDb, persist, addLedger, adRewardStatus, latestSeasonReward, now, LEDGER_PAGE_SIZE, BUFF_ORDER, SILVER_UNLOCK_BOSS_SEQ, AD_REWARD, nextId } from '../db.js';

export const progressOf = p => ({
  playerId: p.playerId, nickname: p.nickname, playerKind: p.playerKind, isSilverUnlocked: p.isSilverUnlocked,
  silverUnlockBossSeq: p.isSilverUnlocked ? null : SILVER_UNLOCK_BOSS_SEQ,
  bronzeBestBossesKilled: p.isSilverUnlocked ? null : p.bronzeBest
});

export const playerHandlers = [
  route('getMyProgress', ({ request }) => {
    const auth = authenticate(request);
    return auth.error || ok(progressOf(auth.player));
  }),

  route('getMyWallet', ({ request, url }) => {
    const auth = authenticate(request);
    if (!auth.error && badGame(url)) return fail('400012');
    return auth.error || ok({ coins: auth.player.coins, latestSeasonReward: latestSeasonReward(auth.player.playerId) });
  }),

  route('listMyCoinLedgerEntries', ({ request, url }) => {
    const auth = authenticate(request);
    if (auth.error) return auth.error;
    if (badGame(url)) return fail('400012');
    const raw = url.searchParams.get('page');
    if (raw !== null && !/^-?\d+$/.test(raw)) return fail('400009');
    const page = raw === null ? 1 : Number(raw);
    if (page < 1) return fail('400007');
    const mine = getDb().ledger.filter(e => e.playerId === auth.player.playerId)
      .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt) || Number(b.ledgerEntryId) - Number(a.ledgerEntryId));
    const items = mine.slice((page - 1) * LEDGER_PAGE_SIZE, page * LEDGER_PAGE_SIZE)
      .map(({ playerId, ...e }) => e);
    return ok({ items, totalCount: mine.length, page, hasNext: page * LEDGER_PAGE_SIZE < mine.length });
  }),

  // 領取廣告獎勵.feature: signed in only -> open (eco003) -> daily limit (eco001) -> cooldown (eco002); limit wins over cooldown
  route('claimAdReward', ({ request }) => {
    const auth = authenticate(request);
    if (auth.error) return auth.error;
    const before = adRewardStatus(auth.player.playerId);
    if (!before.isEnabled) return fail('eco003');
    if (before.remainingCount === 0) return fail('eco001');
    if (before.nextClaimableAt) return fail('eco002');
    addLedger(auth.player.playerId, { ledgerSource: 'AD_REWARD', coinDelta: AD_REWARD.coins });
    const db = getDb(), entry = db.ledger[db.ledger.length - 1];
    (db.adEvents || (db.adEvents = [])).push({ playerId: auth.player.playerId, at: now() });
    persist();
    const after = adRewardStatus(auth.player.playerId);
    return ok({ adRewardId: entry.ledgerEntryId, coinsAwarded: AD_REWARD.coins, walletCoins: auth.player.coins,
      remainingCount: after.remainingCount, nextClaimableAt: after.nextClaimableAt }, 201);
  }),

  route('listMyBuffInventories', ({ request }) => {
    const auth = authenticate(request);
    return auth.error || ok({ items: BUFF_ORDER.map(b => ({ buffItem: b, quantity: auth.player.inv[b] ?? 0 })) });
  })
];
