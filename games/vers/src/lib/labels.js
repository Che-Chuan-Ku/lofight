// Player-facing names (prototype/_ux-copy-guidelines.md). No codes or rules are ever shown.
export const BUFFS = {
  ATTACK_SPEED: { name: '攻速 +20%', desc: '砲台射得更快' },
  ATTACK: { name: 'ATK+1', desc: '士兵攻擊 +1' },
  CANNON: { name: '砲台', desc: '開局就有砲擊' },
  LASER: { name: '雷射', desc: '定時清掉一整排' }
};
export const BUFF_ORDER = ['ATTACK_SPEED', 'ATTACK', 'CANNON', 'LASER'];
// Boss sprite per appearance order (src/game/constants.js BOSS_TILES)
export const NETWORK_MSG = '連線不穩，請再試一次';

// D26: player-visible tier names. API / data keep BRONZE / SILVER; the screen only ever shows NORMAL / EXTRA, and the
// difference between them is carried by the badge and colors (D27), never by descriptive words.
export const TIER_NAME = { BRONZE: 'NORMAL', SILVER: 'EXTRA', bronze: 'NORMAL', silver: 'EXTRA' };
export const tierName = t => TIER_NAME[t] || '';
// gam001 / shp002 carry the old tier name in the backend message: the screen uses this copy instead (INF-1)
export const EXTRA_LOCKED_MSG = 'EXTRA 尚未解鎖';

// FE-47: no result yet reads 尚無成績 instead of 第 0 王. D42: the condition is "NORMAL cleared" (backend: boss `seq` = 9
// down), so the boss number is no longer part of the copy; `seq` is kept for the call sites.
export function lockLine(seq, best) {
  return 'NORMAL 通關後解鎖（目前最佳：' + (best ? '第 ' + best + ' 王' : '尚無成績') + '）';
}

// Nickname errors of the platform account service (PATCH /api/acct/v1/me, SSO phase 2); nicknames are not unique.
export function nicknameError(code) {
  if (code === 'act003') return '暱稱需為 1 到 12 個字';
  if (code === 'act015') return '暱稱含有不能使用的字';
  if (code === 'act010' || code === 'act011') return '登入已失效，請重新登入';
  return NETWORK_MSG;
}

// Sign-in prompts (signed out = playable, nothing saved). Same tone as the former login banner.
export const LOGIN_PROMPT = {
  settle: '這一局沒有記錄。登入後，之後的成績才會保留。',
  buy: '購買需要先登入',
  ad: '登入後才能領取獎勵',
  nickname: '登入後可設定暱稱',
  extra: '登入後開放'
};

/** Result-screen "next goal" line (G09) while EXTRA is locked; null once unlocked (FE-22: no coin target). */
export function nextGoal(progress) {
  if (!progress) return null;
  if (!progress.isSilverUnlocked) {
    const best = progress.bronzeBestBossesKilled ?? 0;
    const seq = progress.silverUnlockBossSeq ?? 9;
    if (best >= seq - 1) return { text: '挑戰 NORMAL 第 ' + seq + ' 王，解鎖 EXTRA' };
    return { pre: '擊敗第 ', num: best + 1, post: ' 王就破紀錄' };
  }
  return null;
}

// 贊助 card on the shop (D43). CHANGE 2026-12-15: sponsorship moved to the platform page; the card only links there.
// No copy mentions coins, rewards, amounts or how the leaderboard frame is decided.
export const TOPUP = {
  name: '贊助支持',
  cardDesc: '為你製作專屬排行榜特效',
  go: '贊助',
  // wallet label of old TOPUP ledger rows (the game no longer writes them)
  ledger: '贊助'
};
