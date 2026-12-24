// ver.S contract (/api/csg/v1: createRun, settleRun, getLeaderboard) plus one new field, `game`.
// Builds talk to the real backend; the dev server uses the local backend below unless VITE_API_MOCK=false, and a build
// uses it only with VITE_API_MOCK=true (e2e). An older backend (before migration V9) would treat a ver.C run as ver.S; replies that do not echo
// game = VERC are refused, so such a run is never settled. See docs/backend-integration.md.
import { z } from 'zod';
import { LEVELS } from '../game/levels.js';

export const GAME = 'VERC';
const BASE = (import.meta.env.VITE_API_BASE_URL || '/api/csg/v1').replace(/\/$/, '');
export const isLocal = import.meta.env.DEV ? import.meta.env.VITE_API_MOCK !== 'false' : import.meta.env.VITE_API_MOCK === 'true';

const Entry = z.object({ rank: z.number().int(), playerId: z.string(), nickname: z.string(), isVictory: z.boolean(), gameSeconds: z.number().int(), bossesKilled: z.number().int(), settledAt: z.string() });
const SCHEMAS = {
  createRun: z.object({ game: z.literal(GAME), runId: z.string(), tier: z.string(), boardVersion: z.string(), startedAt: z.string(), runState: z.string() }),
  settleRun: z.object({ game: z.literal(GAME), runId: z.string(), runState: z.string(), coinsAwarded: z.number().int(), walletCoins: z.number().int(), bossRewards: z.array(z.object({ bossSeq: z.number().int(), coins: z.number().int() })) }),
  getLeaderboard: z.object({ game: z.literal(GAME), boardVersion: z.string(), tier: z.string(), entries: z.array(Entry).max(15), myRank: Entry.nullable().optional() }),
};

export class ApiError extends Error {
  constructor(kind, code) { super(code); this.kind = kind; this.code = code; }
}

// Set by lib/session.js (platform account client).
let tokenProvider = async () => null;
let recoverToken = async () => null;
export const configureAuth = ({ getAccessToken, recover }) => { tokenProvider = getAccessToken; recoverToken = recover; };

async function remote(op, method, path, body) {
  const token = await tokenProvider().catch(() => null);
  try { return await send(op, method, path, body, token); } catch (e) {
    // One forced renewal when the server refuses the token; settling is idempotent, and a refused request did nothing.
    if (!/^401/.test(e.code)) throw e;
    const fresh = await recoverToken().catch(() => null);
    if (!fresh) throw e;
    return send(op, method, path, body, fresh);
  }
}

async function send(op, method, path, body, token) {
  let json;
  try {
    const res = await fetch(BASE + path, {
      method, cache: 'no-store', signal: AbortSignal.timeout(10000),
      headers: { Accept: 'application/json', ...(body && { 'Content-Type': 'application/json' }), ...(token && { Authorization: `Bearer ${token}` }) },
      body: body && JSON.stringify(body),
    });
    json = await res.json();
  } catch { throw new ApiError('network', 'NETWORK'); }
  if (json?.status !== 'success') throw new ApiError('http', String(json?.code));
  const parsed = SCHEMAS[op].safeParse(json.data);
  if (!parsed.success) throw new ApiError('schema', 'SCHEMA');
  return parsed.data;
}

// --- local backend: same rules the server should enforce, kept in localStorage ---
const KEY = 'verc.backend.v2';
const BOARD = __APP_VERSION__.split('.').slice(0, 2).join('.');
const REWARDS = [5, 10, 15, 25, 45];
const load = () => { try { return { coins: 0, runs: {}, scores: [], ...JSON.parse(localStorage.getItem(KEY)) }; } catch { return { coins: 0, runs: {}, scores: [] }; } };
const save = (db) => { try { localStorage.setItem(KEY, JSON.stringify(db)); } catch { throw new ApiError('storage', 'STORAGE'); } };
// Losses rank by levels cleared, then by how early the last one was cleared: idling before a jam gains nothing.
const better = (a, b) => Number(b.isVictory) - Number(a.isVictory) || b.cleared - a.cleared || (a.isVictory ? a.gameSeconds - b.gameSeconds : (a.clearedAt || 0) - (b.clearedAt || 0));

const local = {
  createRun({ tier }) {
    const db = load();
    const run = { game: GAME, runId: crypto.randomUUID?.() || String(Date.now()), tier, boardVersion: BOARD, startedAt: new Date().toISOString(), runState: 'IN_PROGRESS' };
    db.runs = { [run.runId]: run }; // only the latest run can be settled
    save(db);
    return run;
  },
  settleRun({ runId, gameSeconds, isVictory, bossKills, deathCause }) {
    const db = load();
    const run = db.runs[runId];
    if (!run) throw new ApiError('http', '404001');
    if (run.result) return run.result;
    const ordered = bossKills.every((k, i) => k.bossSeq === i + 1 && k.killedAtSecond <= gameSeconds && (!i || k.killedAtSecond >= bossKills[i - 1].killedAtSecond));
    const elapsed = (Date.now() - Date.parse(run.startedAt)) / 1000;
    if (!ordered || isVictory !== (bossKills.length === LEVELS.length) || (!isVictory && !deathCause) || elapsed + 1 < gameSeconds) throw new ApiError('http', 'gam004');
    const bossRewards = bossKills.map((k) => ({ bossSeq: k.bossSeq, coins: REWARDS[k.bossSeq - 1] }));
    const coinsAwarded = bossRewards.reduce((n, r) => n + r.coins, 0);
    db.coins += coinsAwarded;
    db.scores.push({ isVictory, gameSeconds, cleared: bossKills.length, clearedAt: bossKills.at(-1)?.killedAtSecond ?? 0, settledAt: new Date().toISOString() });
    db.scores = db.scores.sort(better).slice(0, 15);
    run.result = { game: GAME, runId, runState: 'SETTLED', coinsAwarded, walletCoins: db.coins, bossRewards };
    save(db);
    return run.result;
  },
  getLeaderboard({ tier }) {
    const entries = load().scores.map((s, i) => ({ rank: i + 1, playerId: 'local', nickname: '你', isVictory: s.isVictory, gameSeconds: s.gameSeconds, bossesKilled: s.cleared, settledAt: s.settledAt }));
    return { game: GAME, boardVersion: BOARD, tier, entries, myRank: entries[0] || null };
  },
};

const call = (op, args, method, path, body) => (isLocal ? Promise.resolve().then(() => SCHEMAS[op].parse(local[op](args))) : remote(op, method, path, body));

export const createRun = (tier = 'BRONZE') => call('createRun', { tier }, 'POST', '/runs', { game: GAME, tier });
export const settleRun = (runId, body) => call('settleRun', { runId, ...body }, 'POST', `/runs/${encodeURIComponent(runId)}/actions/settle`, body);
export const getLeaderboard = (tier = 'BRONZE') => call('getLeaderboard', { tier }, 'GET', `/leaderboards?game=${GAME}&tier=${tier}`);

// A cleared level maps to one "boss" of the shared contract; seconds are cumulative over the run.
export function buildSettlement({ clears, seconds, isVictory }) {
  const body = {
    gameSeconds: Math.floor(seconds),
    isVictory,
    bossKills: clears.map((t, i) => ({ bossSeq: i + 1, killedAtSecond: Math.floor(t) })),
  };
  if (!isVictory) { body.deathCause = 'SLOTS_JAMMED'; body.deathBossSeq = clears.length + 1; }
  return body;
}
