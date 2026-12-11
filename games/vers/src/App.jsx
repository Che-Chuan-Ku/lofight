import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { useGame } from './hooks/useGame.js';
import Hud from './components/Hud.jsx';
import ChoiceBox from './components/ChoiceBox.jsx';
import RestBox from './components/RestBox.jsx';
import ConfirmBox from './components/ConfirmBox.jsx';
import HomePage from './pages/HomePage.jsx';
import LoadoutPage from './pages/LoadoutPage.jsx';
import ResultPage from './pages/ResultPage.jsx';
import WalletPage from './pages/WalletPage.jsx';
import PrivacyPage from './pages/PrivacyPage.jsx';
import ChangelogPage from './pages/ChangelogPage.jsx';
import ShopPage from './pages/ShopPage.jsx';
import LeaderboardPage from './pages/LeaderboardPage.jsx';
import { getMyProgress, getMyWallet, createRun, settleRun } from './lib/api/index.js';
import { initSession, login, logout, subscribe, getSession } from './lib/session.js';
import { buildSettlement } from './lib/settlement.js';
import { pendingSeasonNotice, markSeasonNoticeShown } from './lib/seasonNotice.js';
import { nextGoal, TOPUP, LOGIN_PROMPT } from './lib/labels.js';
import { TOPUP_ID_RE, getPendingTopup } from './lib/topup.js';
import { TILES_DATA_URI } from './game/tiles.js';

// settleRun error codes that mean the run is finished without a result (BDY-02 check failed, BDY-06 abandoned)
const SETTLE_INVALID_CODES = new Set(['gam003', 'gam004']);

// D49: back from ECPay the URL carries ?topup=<order id>. It is read once at load (module scope, so StrictMode's double
// render cannot see an already-cleaned URL) and the parameter is removed; a pending id from sessionStorage covers the back button.
let topupFromUrl = false;   // the id came from ?topup= (ECPay sent the player back), not only from the pending marker
function readTopupReturn() {
  if (typeof window === 'undefined') return null;
  const parts = window.location.search.replace(/^\?/, '').split('&').filter(Boolean);
  const hit = parts.find(p => p.startsWith('topup='));
  if (hit === undefined) return getPendingTopup();
  // drop only the topup parameter and keep every other one exactly as it was (e.g. ?debug)
  const rest = parts.filter(p => p !== hit).join('&');
  window.history.replaceState(null, '', window.location.pathname + (rest ? '?' + rest : '') + window.location.hash);
  const id = decodeURIComponent(hit.slice(6));
  topupFromUrl = TOPUP_ID_RE.test(id);
  return topupFromUrl ? id : getPendingTopup();
}
const TOPUP_RETURN = readTopupReturn();

// Screens: home | ready (silver loadout) | game | result | wallet | shop | board | privacy | changelog.
// Sign-in is the platform's page (/login.html?next=/vers/, lib/session.js login()); signed out the game is playable but
// no API call that needs a player is made (no run, no settlement, no coins, no board entry).
export default function App() {
  const appRef = useRef(null), stageRef = useRef(null), canvasRef = useRef(null), startKeyRef = useRef(null);
  const sceneryRef = useRef(true);
  const { ui, hint, start, restart, pause, pickChoice, pickRest, leave, summary } = useGame({ canvasRef, appRef, stageRef, startKeyRef, sceneryRef });

  const session = useSyncExternalStore(subscribe, getSession);
  const [screen, setScreen] = useState(TOPUP_RETURN ? 'shop' : 'home');
  const [topupId, setTopupId] = useState(TOPUP_RETURN);   // order to confirm on the shop, only for the first visit
  const [progress, setProgress] = useState(null);
  const [coins, setCoins] = useState(null);
  const [loadError, setLoadError] = useState(false);
  const [starting, setStarting] = useState(null);
  const [run, setRun] = useState(null);              // { runId|null, tier, buff, status, body, result, settlement, seen }
  const [lastBuff, setLastBuff] = useState(null);
  const [seasonNotice, setSeasonNotice] = useState(null);   // D38: [{ key, text }] lines still owed on 首頁
  const [banner, setBanner] = useState(null);        // { text, on: 'shop', kind: 'login' | 'sponsor' }: sign-in prompts

  useEffect(() => { document.documentElement.style.setProperty('--tiles', `url("${TILES_DATA_URI}")`); }, []);
  useEffect(() => {
    document.body.classList.toggle('home', screen === 'home');
    document.body.classList.toggle('in-run', screen !== 'home');
    if (screen !== 'home') window.scrollTo(0, 0);
    window.dispatchEvent(new Event('resize'));
  }, [screen]);

  const refreshAccount = useCallback(async () => {
    setLoadError(false);
    try {
      const s = await initSession();
      if (!s.loggedIn) { setProgress(null); setCoins(null); setSeasonNotice(null); return null; }
      const [p, w] = await Promise.all([getMyProgress(), getMyWallet()]);
      setProgress(p); setCoins(w.coins);
      // FE-53: the season notice rides on the wallet call 首頁 already makes (no extra request)
      setSeasonNotice(pendingSeasonNotice(w.latestSeasonReward));
      return p;
    } catch (_) { setLoadError(true); return null; }
  }, []);
  useEffect(() => { refreshAccount(); }, [refreshAccount]);
  // signed in / out in another tab or page, or the platform nickname changed: reload the player's state
  const signedIn = session.loggedIn;
  const firstSession = useRef(true);
  useEffect(() => {
    if (!session.ready) return;
    if (firstSession.current) { firstSession.current = false; return; }
    refreshAccount();
  }, [session.ready, signedIn, session.nickname, refreshAccount]);

  const go = to => {
    if (screen === 'result' && run) setRun(r => ({ ...r, seen: true }));
    if (to !== 'result' && to !== 'shop') setBanner(null);
    if (to !== 'shop') setTopupId(null);
    // the wallet belongs to a signed-in player: signed out, its entry leads to the sign-in page
    if (to === 'wallet' && !getSession().loggedIn) { login(); return; }
    setScreen(to);
  };

  // ---- runs ----
  const launch = (tier, buff, runId, signedOut = false) => {
    start({ tier, buff });              // engine first: its phase leaves 'end' in the same render as the screen switch
    setRun({ runId, tier, buff, status: 'playing', signedOut });
    setScreen('game');
  };
  const startBronze = async () => {
    if (starting) return;
    setStarting('bronze');
    try {
      // signed out: the run is played locally only and never sent (nothing is saved)
      if (!(await initSession()).loggedIn) { launch('bronze', null, null, true); return; }
      const r = await createRun({ tier: 'BRONZE' });
      launch('bronze', null, r.runId);
    } catch (_) {
      // Backend unreachable: bronze still plays (the game must never be blocked); the result says it was not saved.
      launch('bronze', null, null);
    } finally { setStarting(null); }
  };
  // silver loadout start: returns 'ok' | 'rejected' (gam002) | 'locked' (gam001) | 'network'
  const startSilver = async buff => {
    try {
      const r = await createRun({ tier: 'SILVER', buffItems: buff ? [buff] : [] });
      setLastBuff(buff);
      launch('silver', buff, r.runId);
      return 'ok';
    } catch (e) {
      if (e.code === 'gam002') return 'rejected';
      if (e.code === 'gam001') { refreshAccount(); go('home'); return 'locked'; }
      return 'network';
    }
  };
  // same run, no new createRun, no buff spent again (AMB-01). The engine restarts with the tier and buff it is
  // running (FE-43), so the loadout can never be lost through React state; settlement keeps run.runId.
  const restartNow = () => restart();
  // 回首頁 from the restart box (user 2026-11-04): the run is dropped unsettled (no coins, an equipped buff stays spent;
  // the backend run is left open and times out as abandoned), the engine goes back to its intro state.
  const leaveRun = () => { leave(); setRun(null); refreshAccount(); go('home'); };

  const settle = useCallback(async (r) => {
    setRun(x => ({ ...x, status: 'submitting' }));
    try {
      const s = await settleRun({ runId: r.runId, settlement: r.body });
      setCoins(s.walletCoins);
      setRun(x => ({ ...x, status: 'ok', settlement: s }));
      getMyProgress().then(setProgress, () => {});
    } catch (e) {
      // D-02 (結算對局 BDY-02/06): only gam003 (check failed) / gam004 (abandoned) make the run 本局成績無效 — the run
      // is over on the backend. Everything else (network, 5xx, other 4xx, schema drift) is a retryable error and
      // the run is not marked settled; a resend is idempotent on the backend.
      if (e.kind === 'http' && SETTLE_INVALID_CODES.has(e.code)) setRun(x => ({ ...x, status: 'invalid' }));
      else setRun(x => ({ ...x, status: 'error' }));
    }
  }, []);

  // a finished game goes to the result screen and settles once
  useEffect(() => {
    if (ui.phase !== 'end' || screen !== 'game' || !run || run.status !== 'playing') return;
    const sum = summary();
    const body = buildSettlement(sum);
    // signedout: played while signed out, never sent; offline: signed in but the run could not be opened
    const next = { ...run, body, result: sum.result, status: run.runId ? 'submitting' : run.signedOut ? 'signedout' : 'offline' };
    setRun(next);
    setScreen('result');
    if (run.runId) settle(next);
  }, [ui.phase, screen, run, summary, settle]);

  const again = () => {
    if (!run || run.tier === 'bronze') { go('home'); startBronze(); }
    else go('ready');
  };

  const playing = screen === 'game' && ui.phase !== 'intro' && ui.phase !== 'end';
  sceneryRef.current = screen !== 'game';
  const bannerFor = on => (banner && banner.on === on ? banner.text : null);
  const closeBanner = () => setBanner(null);
  const sponsorLogin = () => setBanner({ text: TOPUP.loginFirst, on: 'shop', kind: 'sponsor' });
  // signed out, 購買 shows the sign-in prompt instead of buying; returns true when it did
  const interceptBuy = () => {
    if (getSession().loggedIn) return false;
    setBanner({ text: LOGIN_PROMPT.buy, on: 'shop', kind: 'login' });
    return true;
  };
  const loginPrompt = text => setBanner({ text, on: 'shop', kind: 'login' });
  const goal = nextGoal(progress);

  let page = null;
  if (screen === 'home') {
    page = <HomePage session={session} progress={progress} coins={coins} loadError={loadError} onRetry={refreshAccount}
      onNickname={setProgress} onBronze={startBronze} onSilver={() => go('ready')} onGo={go} starting={starting}
      onLogin={login} onLogout={async () => { await logout(); refreshAccount(); }}
      seasonNotice={seasonNotice}
      onSeasonNoticeShown={() => { if (seasonNotice) markSeasonNoticeShown(seasonNotice); }} onSeasonNoticeClose={() => setSeasonNotice(null)} />;
  } else if (screen === 'ready') page = <LoadoutPage preselect={lastBuff} onBack={() => go('home')} onStart={startSilver} />;
  else if (screen === 'result' && run && run.body) {
    page = <ResultPage run={run} goal={goal} onAgain={again} onHome={() => { refreshAccount(); go('home'); }}
      onRetry={() => settle(run)} onLogin={login} />;
  } else if (screen === 'wallet') page = <WalletPage onBack={() => go('home')} onShop={() => go('shop')} onCoins={setCoins} />;
  else if (screen === 'shop') {
    page = <ShopPage onBack={() => go('home')} coins={coins} onCoins={setCoins} banner={bannerFor('shop')} signedIn={signedIn}
      onBuyIntercept={interceptBuy} onLoginPrompt={loginPrompt} onSponsorLogin={sponsorLogin} nickname={progress ? progress.nickname : null} returnTopupId={topupId} topupFromBack={!topupFromUrl}
      onBannerLogin={login} onBannerClose={closeBanner} />;
  } else if (screen === 'board') page = <LeaderboardPage onBack={() => go('home')} onPlay={() => go('home')} signedIn={session.loggedIn} />;
  else if (screen === 'privacy') page = <PrivacyPage onBack={() => go('home')} />;
  else if (screen === 'changelog') page = <ChangelogPage onBack={() => go('home')} />;

  return (
    <div id="app" ref={appRef}>
      <div id="stage" ref={stageRef} data-menu={screen !== 'game' ? '' : undefined}>
        <canvas id="c" ref={canvasRef} aria-label="戰場" role="img" />
        <Hud />
        <div id="hint" style={{ opacity: hint && screen === 'game' ? 1 : 0 }}>左右拖曳移動砲台</div>
        {playing && (
          <button id="restart" type="button" aria-label="重新開始" title="重新開始"
            onClick={e => { pause(true); e.currentTarget.blur(); }}>&#8635;</button>
        )}
        {screen === 'game' && ui.phase === 'paused' && <ConfirmBox onYes={restartNow} onNo={() => pause(false)} onHome={leaveRun} />}
        {screen === 'game' && ui.phase === 'rest' && <RestBox onPick={pickRest} />}
        {screen === 'game' && ui.phase === 'choice' && <ChoiceBox cards={ui.choiceCards} onPick={pickChoice} />}
        {page && <div className="v19">{page}</div>}
      </div>
    </div>
  );
}
