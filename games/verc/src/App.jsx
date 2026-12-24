import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import GameView, { clock } from './ui/GameView.jsx';
import { LEVELS } from './game/levels.js';
import { buildSettlement, createRun, getLeaderboard, isLocal, settleRun } from './lib/api.js';
import { getSession, initSession, LOGIN_URL, logout, subscribe } from './lib/session.js';
import { unlockSound } from './lib/sound.js';

// Bump when the level list changes: old times belong to other levels.
const BEST_KEY = 'verc.best.v2';
const readBest = () => { try { return JSON.parse(localStorage.getItem(BEST_KEY)) || {}; } catch { return {}; } };

export default function App() {
  const [screen, setScreen] = useState('home');
  const [level, setLevel] = useState(0);
  const [practice, setPractice] = useState(false);
  const [clears, setClears] = useState([]);   // cumulative seconds at each cleared level
  const [best, setBest] = useState(readBest); // per-level best seconds
  const [result, setResult] = useState(null);
  const [round, setRound] = useState(0);
  const run = useRef(null);
  const [unsaved, setUnsaved] = useState(false); // the run could not be opened on the server
  const session = useSyncExternalStore(subscribe, getSession);
  useEffect(() => { initSession().catch(() => {}); }, []);
  const base = clears.length ? clears[clears.length - 1] : 0;

  function start(at, isPractice) {
    unlockSound();
    setPractice(isPractice);
    setClears([]);
    setLevel(at);
    setRound((n) => n + 1);
    // Signed out: the run is playable but never reaches the server.
    run.current = isPractice ? null : initSession().then((s) => (s.loggedIn ? createRun() : 'signed-out')).catch(() => null);
    setUnsaved(false);
    const mine = run.current;
    mine?.then((r) => { if (run.current === mine) setUnsaved(!r); });
    setScreen('game');
  }

  function finish(isVictory, list, seconds) {
    const body = buildSettlement({ clears: list, seconds, isVictory });
    setScreen('result');
    save(run.current, body);
  }

  // Settling is idempotent on the server, so a dropped connection can simply be sent again.
  async function save(pending, body) {
    const show = (next) => setResult((v) => (v?.pending === pending ? { ...v, ...next } : v)); // ignore answers for an older run
    setResult({ ...body, pending, state: 'saving' });
    try {
      const r = await pending;
      if (r === 'signed-out') { show({ state: 'signed-out' }); return; }
      if (!r) { show({ state: 'failed' }); return; }
      const settled = await settleRun(r.runId, body);
      show({ state: 'saved', coins: settled.coinsAwarded, wallet: settled.walletCoins });
    } catch (e) {
      const refused = /^(gam|400|403|404)/.test(e.code);
      show({ state: 'failed', retry: refused ? null : () => save(pending, body) });
    }
  }

  function onEnd({ won, seconds }) {
    if (won && !(best[level] <= seconds)) {
      const next = { ...best, [level]: seconds };
      setBest(next);
      try { localStorage.setItem(BEST_KEY, JSON.stringify(next)); } catch { /* storage blocked */ }
    }
    if (practice) { setScreen('home'); return; }
    if (!won) { finish(false, clears, base + seconds); return; }
    const list = [...clears, base + seconds];
    setClears(list);
    if (level + 1 < LEVELS.length) setLevel(level + 1); else finish(true, list, base + seconds);
  }

  if (screen === 'game') return <>{unsaved && <p className="unsaved" role="status">連線失敗，這局不會保存</p>}<GameView key={`${round}-${level}`} level={level} total={LEVELS.length} base={base} practice={practice} onEnd={onEnd} onQuit={() => setScreen('home')} /></>;
  if (screen === 'board') return <Board onBack={() => setScreen('home')} />;
  if (screen === 'result') return (
    <main className="menu">
      <h1 className="title">{result.isVictory ? '全線淨空' : `停在第 ${result.deathBossSeq} 關`}</h1>
      <p className="big">{clock(result.gameSeconds)}</p>
      <p className="muted" role="status">
        {result.state === 'saving' && '保存中'}
        {result.state === 'saved' && `獲得 ${result.coins} 金幣，共 ${result.wallet} 金幣`}
        {result.state === 'failed' && '這局沒有保存'}
        {result.state === 'signed-out' && '沒登入，這局沒有保存'}
      </p>
      {result.state === 'failed' && result.retry && <button className="btn" onClick={result.retry}>再存一次</button>}
      {result.state === 'signed-out' && !session.loggedIn && <a className="btn" href={LOGIN_URL}>登入</a>}
      <button className="btn main" onClick={() => start(0, false)}>再來一局</button>
      <button className="btn" onClick={() => setScreen('board')}>排行榜</button>
      <button className="btn" onClick={() => setScreen('home')}>回首頁</button>
    </main>
  );

  return (
    <main className="menu">
      <h1 className="title">DAYWAR<span>ver.C</span></h1>
      <p className="lead">車在停車場卡死，人在輸送帶上繞圈。把對的車開出去。</p>
      <button className="btn main" onClick={() => start(0, false)}>出車</button>
      <button className="btn" onClick={() => setScreen('board')}>排行榜</button>
      <h2 className="sub">單關練習</h2>
      <ul className="levels">
        {LEVELS.map((l, i) => {
          const open = i === 0 || best[i - 1] !== undefined;
          return (
            <li key={l.name}>
              <button disabled={!open} onClick={() => start(i, true)}>
                <b>{i + 1}</b><span>{l.name}</span><small>{best[i] !== undefined ? `${best[i].toFixed(1)} 秒` : open ? '未通過' : '未解鎖'}</small>
              </button>
            </li>
          );
        })}
      </ul>
      {!isLocal && session.ready && (
        <p className="account">
          {session.loggedIn ? <><span>{session.nickname}</span><button onClick={logout}>登出</button></> : <><span>沒登入也能玩，但成績不會保留。</span><a href={LOGIN_URL}>登入</a></>}
        </p>
      )}
      <a className="exit" href="/">所有遊戲</a>
    </main>
  );
}

function Board({ onBack }) {
  const [data, setData] = useState(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => { getLeaderboard().then(setData, () => setFailed(true)); }, []);
  return (
    <main className="menu">
      <h1 className="title small">排行榜</h1>
      {failed && <p className="muted">排行榜讀取失敗</p>}
      {data && !data.entries.length && <p className="muted">還沒有成績。跑完一局就會出現在這裡。</p>}
      {data && data.entries.length > 0 && (
        <ol className="rank">
          {data.entries.map((e) => <li key={e.rank}><b>{e.rank}</b><span>{e.nickname}</span><small>{e.isVictory ? '全線淨空' : `停在第 ${e.bossesKilled + 1} 關`}</small><em>{clock(e.gameSeconds)}</em></li>)}
        </ol>
      )}
      <button className="btn" onClick={onBack}>回首頁</button>
    </main>
  );
}
