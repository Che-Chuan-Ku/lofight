// Session store (SSO phase 2): the platform account is the only sign-in. State comes from the shared account client
// (shared/account-client, init() / onChange); the access token lives in that module's memory only, never in storage.
// Signed out = the game is playable but nothing is saved (no API call that needs a player).
import * as account from '../../../../shared/account-client/account-client.js';
import { configureAuth } from './api/client.js';

// Leftovers of the former in-game login (guest device id, game tokens, guest banner counters): dropped on load
// (site owner ruling: local guest data is discarded, never migrated).
const LEGACY_KEYS = ['csg.session', 'csg.deviceId', 'csg.banner'];
export function clearLegacyStorage() {
  try { for (const k of LEGACY_KEYS) localStorage.removeItem(k); } catch (_) { /* storage blocked: nothing to clear */ }
}
clearLegacyStorage();

// The platform sign-in page; it sends the player back to the game afterwards.
export const LOGIN_URL = '/login.html?next=/vers/';

let state = { ready: false, loggedIn: false, nickname: null };
const listeners = new Set();
function apply(s) {
  const next = { ready: true, loggedIn: !!(s && s.loggedIn), nickname: s && s.account ? s.account.nickname : null };
  if (next.ready === state.ready && next.loggedIn === state.loggedIn && next.nickname === state.nickname) return;
  state = next;
  for (const l of listeners) l();
}
account.onChange(apply);

/** Finds out once whether the visitor is signed in (one refresh call); later calls reuse the answer. */
export function initSession() {
  // init() resolves to the snapshot of its first run; read the current state so a later sign-out is not undone
  return account.init().then(() => { apply(account.getState()); return state; }, () => { apply(account.getState()); return state; });
}

export const getSession = () => state;
export function subscribe(fn) { listeners.add(fn); return () => listeners.delete(fn); }

/** Leaves the game for the platform sign-in page. */
export function login() { window.location.assign(LOGIN_URL); }

/** Platform logout: ends the session on every DAYWAR page, not only in the game. */
export async function logout() {
  try { await account.logout(); } catch (_) { /* offline: the local session is cleared anyway */ }
}

/** Changes the platform-wide nickname; resolves to the new nickname. The answer carries a fresh access token. */
export async function updateNickname(nickname) {
  const a = await account.updateNickname(nickname);
  return a.nickname;
}

export const describeAccountError = account.describeError;

// API client hooks: current token (renewed shortly before expiry), and a forced renewal after a 401.
configureAuth({ getAccessToken: () => account.getAccessToken(), recover: () => account.refresh() });
