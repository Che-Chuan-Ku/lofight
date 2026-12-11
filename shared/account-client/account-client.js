// DAYWAR platform account client: plain ES module, no dependencies. Shared by the platform pages and (later) the games.
//
// Session model
// - The refresh token lives only in an HttpOnly cookie scoped to /api/acct/v1/session; this file never sees it.
// - The access token (JWT, 15 min) is kept in this module's memory only: never localStorage / sessionStorage.
// - init() runs one refresh on page load to find out whether the visitor is signed in.
// - getAccessToken() renews shortly before expiry; concurrent callers share one renewal, and renewals from several
//   tabs are serialised with the Web Locks API so two tabs never present the same (single-use) refresh token.
//
// API
//   init() -> Promise<{ loggedIn, account }>
//   register(email, password) / loginWithPassword(email, password) / loginWithGoogle(idToken) -> Promise<account>
//   logout() -> Promise<void>
//   getAccessToken() -> Promise<string|null>
//   refresh() -> Promise<string|null>; renews now even if the current token looks valid (a game API answered 401)
//   getState() -> { loggedIn, account }
//   onChange(fn) -> unsubscribe; fn(state) runs on every sign-in, sign-out and profile change
//   updateNickname(nickname) -> Promise<account>
//   describeError(error) -> player-facing message (Traditional Chinese)
// account = { id, nickname, loginMethods: ['password' | 'google'] }. No email address is ever exposed.

const BASE = '/api/acct/v1';
const RENEW_BEFORE_MS = 60 * 1000;
const LOCK_NAME = 'daywar-account-refresh';

export class AccountError extends Error {
  constructor(status, code, message) {
    super(message || code || 'account error');
    this.name = 'AccountError';
    this.status = status;
    this.code = code;
  }
}

let account = null;
let accessToken = null;
let expiresAt = 0;
let initPromise = null;
let renewing = null;
const listeners = new Set();

// Other tabs: a sign-out ends this tab's session too; a sign-in makes this tab pick the session up.
const channel = typeof BroadcastChannel === 'function' ? new BroadcastChannel('daywar-account') : null;
if (channel) {
  channel.onmessage = (e) => {
    if (e.data === 'logout') clearSession();
    else if (e.data === 'login' && !account) renew().catch(() => {});
  };
}

function snapshot() {
  return { loggedIn: !!account, account: account ? { ...account, loginMethods: [...account.loginMethods] } : null };
}

function emit() {
  const s = snapshot();
  listeners.forEach((fn) => {
    try { fn(s); } catch (err) { console.error(err); }
  });
}

function applySession(data) {
  account = data.account;
  accessToken = data.accessToken;
  expiresAt = Date.now() + Number(data.expiresIn || 0) * 1000;
  emit();
}

function clearSession() {
  const had = !!account;
  account = null;
  accessToken = null;
  expiresAt = 0;
  if (had) emit();
}

async function call(method, path, { body, token, cookie } = {}) {
  const headers = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = 'Bearer ' + token;
  // Cookie endpoints also check Origin; the custom header cannot be sent cross-site without a CORS preflight.
  if (cookie) headers['X-DW-Auth'] = '1';
  let res;
  try {
    res = await fetch(BASE + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      credentials: 'same-origin',
      cache: 'no-store'
    });
  } catch (err) {
    throw new AccountError(0, 'network');
  }
  if (res.status === 204) return null;
  let json = null;
  try { json = await res.json(); } catch (err) { json = null; }
  if (!res.ok || !json || json.status !== 'success') {
    throw new AccountError(res.status, json && json.code, json && json.message);
  }
  return json.data;
}

function withRefreshLock(fn) {
  if (typeof navigator !== 'undefined' && navigator.locks && navigator.locks.request) {
    return navigator.locks.request(LOCK_NAME, fn);
  }
  return fn();
}

/** One renewal at a time (per tab and across tabs). Resolves true when a session is active afterwards. */
function renew() {
  if (!renewing) {
    renewing = withRefreshLock(async () => {
      try {
        applySession(await call('POST', '/session/refresh', { cookie: true }));
        return true;
      } catch (err) {
        if (err.status === 401 || err.status === 403) {
          clearSession();
          return false;
        }
        throw err;
      }
    }).finally(() => { renewing = null; });
  }
  return renewing;
}

export function init() {
  if (!initPromise) {
    initPromise = renew()
      .then(() => snapshot())
      .catch(() => snapshot());
  }
  return initPromise;
}

export function getState() {
  return snapshot();
}

export function onChange(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

function signedIn(data) {
  applySession(data);
  if (channel) channel.postMessage('login');
  return snapshot().account;
}

export async function register(email, password) {
  return signedIn(await call('POST', '/accounts', { body: { email, password } }));
}

export async function loginWithPassword(email, password) {
  return signedIn(await call('POST', '/session/password', { body: { email, password } }));
}

export async function loginWithGoogle(idToken) {
  return signedIn(await call('POST', '/session/google', { body: { idToken } }));
}

export async function logout() {
  try {
    await call('POST', '/session/logout', { cookie: true });
  } finally {
    clearSession();
    if (channel) channel.postMessage('logout');
  }
}

export async function getAccessToken() {
  await init();
  if (accessToken && Date.now() < expiresAt - RENEW_BEFORE_MS) return accessToken;
  if (!account) return null;
  const ok = await renew();
  return ok ? accessToken : null;
}

export async function refresh() {
  await init();
  if (!account) return null;
  const ok = await renew();
  return ok ? accessToken : null;
}

export async function updateNickname(nickname) {
  let token = await getAccessToken();
  if (!token) throw new AccountError(401, 'act011');
  try {
    applySession(await call('PATCH', '/me', { body: { nickname }, token }));
  } catch (err) {
    if (err.status !== 401) throw err;
    // Token rejected (e.g. clock skew): renew once and retry.
    if (!(await renew())) throw err;
    token = accessToken;
    applySession(await call('PATCH', '/me', { body: { nickname }, token }));
  }
  return snapshot().account;
}

const MESSAGES = {
  network: '連線出了點問題，請稍後再試。',
  act001: 'Email 格式不正確，請檢查後再試。',
  act002: '密碼需為 8 到 72 個字元。',
  act003: '暱稱需為 1 到 12 個字。',
  act004: '這個 Email 已經註冊過了，請直接登入。',
  act005: 'Email 或密碼不正確。',
  act006: '嘗試太多次，請稍後再試。',
  act007: '嘗試太多次，請稍後再試。',
  act008: '目前無法使用 Google 登入。',
  act009: 'Google 登入沒有成功，請再試一次。',
  act010: '登入已失效，請重新登入。',
  act011: '登入已失效，請重新登入。',
  act013: '這個帳號目前無法用這個方式登入，請透過聯絡我們處理。',
  act015: '暱稱含有不能使用的字或符號，換一個吧。'
};

export function describeError(err) {
  const code = err && err.code;
  return MESSAGES[code] || '系統忙碌中，請稍後再試。';
}
