// Platform account service stand-in (/api/acct/v1, SSO phase 2), only what the game uses through
// shared/account-client: session refresh (cookie), logout, profile and nickname change. The signed-in account maps to
// one mock player (db.account.playerId); the "cookie" is db.account.loggedIn.
import { http, HttpResponse } from 'msw';
import { getDb, persist, issueToken, BANNED_WORDS } from '../db.js';

const BASE = '/api/acct/v1';
const MESSAGES = { act003: '暱稱需為 1 到 12 個字', act010: '登入已失效，請重新登入', act011: '請先登入', act015: '暱稱含有不允許的字詞或字元' };
const STATUS = { act003: 400, act010: 401, act011: 401, act015: 400 };

const okJson = data => HttpResponse.json({ status: 'success', code: '200000', message: '成功', data });
const err = code => HttpResponse.json({ status: 'error', code, message: MESSAGES[code], data: {} }, { status: STATUS[code] });

function signedInPlayer() {
  const db = getDb();
  return db.account && db.account.loggedIn ? db.players[db.account.playerId] || null : null;
}
// sponsorTier (0 | 1 | 2): the platform account's sponsor level, also carried in the real access token (CHANGE 2026-12-15).
const profile = p => ({ id: getDb().account.accountId, nickname: p.nickname, loginMethods: ['password'], sponsorTier: p.sponsorTier || 0 });
const session = p => ({ accessToken: issueToken(p.playerId).accessToken, tokenType: 'Bearer', expiresIn: 900, account: profile(p) });

function bearerPlayer(request) {
  const h = request.headers.get('Authorization') || '';
  const t = getDb().tokens[h.replace(/^Bearer\s+/, '')];
  if (!t || t.expired) return null;
  const p = signedInPlayer();
  return p && p.playerId === t.playerId ? p : null;
}

// Same rules as platform/account AccountService.validateNickname: strip, 1-12 characters (act003), no hidden /
// special space characters and no banned word (act015). Nicknames are not unique.
function validate(raw) {
  if (typeof raw !== 'string') return { code: 'act003' };
  const nick = raw.replace(/^[\s　]+|[\s　]+$/g, '');
  const n = [...nick].length;
  if (n < 1 || n > 12) return { code: 'act003' };
  if (/[\p{Cc}\p{Cf}\p{Zl}\p{Zp}\p{Co}]|[^\S ]|(?! )\p{Zs}/u.test(nick)) return { code: 'act015' };
  const fold = s => s.normalize('NFKC').toLowerCase();
  if (BANNED_WORDS.some(w => fold(nick).includes(fold(w)))) return { code: 'act015' };
  return { nick };
}

export const accountHandlers = [
  http.post(BASE + '/session/refresh', () => {
    const db = getDb();
    if (db.account && db.account.failRefresh) return HttpResponse.error();
    const p = signedInPlayer();
    return p ? okJson(session(p)) : err('act010');
  }),
  http.post(BASE + '/session/logout', () => {
    const db = getDb();
    if (db.account) db.account.loggedIn = false;
    persist();
    return new HttpResponse(null, { status: 204 });
  }),
  http.get(BASE + '/me', ({ request }) => {
    const p = bearerPlayer(request);
    return p ? okJson(profile(p)) : err('act011');
  }),
  http.patch(BASE + '/me', async ({ request }) => {
    const p = bearerPlayer(request);
    if (!p) return err('act011');
    let body = null;
    try { body = await request.json(); } catch (_) { body = null; }
    const v = validate(body && body.nickname);
    if (v.code) return err(v.code);
    p.nickname = v.nick; persist();
    return okJson(session(p));
  })
];
