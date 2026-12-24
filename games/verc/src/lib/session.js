// Sign-in state from the shared platform account client; the access token stays in that module's memory only.
// Signed out = every level is playable but no run is created or settled. The local backend needs no account.
import * as account from '../../../../shared/account-client/account-client.js';
import { configureAuth, isLocal } from './api.js';

export const LOGIN_URL = '/login.html?next=/verc/';

let state = { ready: isLocal, loggedIn: isLocal, nickname: null };
const listeners = new Set();
function apply(s) {
  const next = { ready: true, loggedIn: !!s?.loggedIn, nickname: s?.account?.nickname ?? null };
  if (next.ready === state.ready && next.loggedIn === state.loggedIn && next.nickname === state.nickname) return;
  state = next;
  for (const l of listeners) l();
}

export const getSession = () => state;
export function subscribe(fn) { listeners.add(fn); return () => listeners.delete(fn); }
export const logout = () => account.logout().catch(() => { /* offline: the local session is cleared anyway */ });

let first = null;
/** Finds out once whether the visitor is signed in. */
export function initSession() {
  if (isLocal) return Promise.resolve(state);
  first ??= account.init().catch(() => null).then(() => { apply(account.getState()); return state; });
  // The account client has no timeout of its own; a hung check must not leave the result screen saving forever.
  return Promise.race([first, new Promise((_, no) => { setTimeout(() => no(new Error('account timeout')), 10000); })]);
}

if (!isLocal) {
  account.onChange(apply);
  configureAuth({ getAccessToken: account.getAccessToken, recover: account.refresh });
}
