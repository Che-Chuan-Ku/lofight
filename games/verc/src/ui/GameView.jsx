import { useEffect, useRef, useState } from 'react';
import { createGame } from '../game/engine.js';
import { createRenderer } from '../game/render.js';
import { fitView } from '../game/view.js';
import { isMuted, play, setMuted, unlockSound } from '../lib/sound.js';

export const clock = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;

// Runs one level. onEnd({ won, seconds }) fires once, after the player leaves the end panel or clears the level.
export default function GameView({ level, total, base, practice, onEnd, onQuit }) {
  const canvasRef = useRef(null);
  const gameRef = useRef(null);
  const viewRef = useRef(null);
  const timeRef = useRef(null);
  const leftRef = useRef(null);
  const [phase, setPhase] = useState('play');
  const [paused, setPaused] = useState(false);
  const [mute, setMute] = useState(isMuted());
  const [note, setNote] = useState(level === 0 ? '點一台車，沿箭頭開出去接同色的人' : '');
  const pausedRef = useRef(false);
  pausedRef.current = paused;

  useEffect(() => {
    const el = canvasRef.current;
    const ctx = el.getContext('2d');
    const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
    const game = createGame(level, (name) => {
      play(name);
      if (name === 'full') setNote('車位滿了，等一台開走');
      if (name === 'go' || name === 'depart') setNote('');
      if (name === 'won' || name === 'lost') setPhase(name);
    });
    gameRef.current = game;
    if (import.meta.env.DEV || import.meta.env.VITE_DEBUG === '1') window.__game = game;

    let renderer;
    let scale = 0;
    let view;
    let key = '';
    const fit = () => {
      const board = el.parentElement;
      const cw = board.clientWidth;
      const ch = board.clientHeight;
      if (!cw || !ch) return;
      const pad = getComputedStyle(board);
      view = fitView(cw, ch, parseFloat(pad.paddingTop) || 0, parseFloat(pad.paddingBottom) || 0);
      viewRef.current = view;
      if (import.meta.env.DEV || import.meta.env.VITE_DEBUG === '1') window.__view = view;
      const next = Math.min(2.5, view.scale * Math.min(devicePixelRatio || 1, 2.5));
      const nextKey = [cw, ch, next, view.y0].join();
      if (nextKey === key) return;
      key = nextKey;
      scale = next;
      el.width = Math.round(view.w * scale);
      el.height = Math.round(view.h * scale);
      renderer = createRenderer(scale, view);
      // The readouts sit in fixed spots of the playfield, so CSS needs its scale and origin.
      board.style.setProperty('--s', view.scale);
      board.style.setProperty('--y0', view.y0);
    };
    fit();
    const ro = new ResizeObserver(fit);
    ro.observe(el.parentElement);

    // Phones held sideways leave no room for the board: pause, and CSS shows the turn hint.
    const flat = matchMedia('(orientation: landscape) and (max-height: 500px)');
    let raf;
    let last = performance.now();
    const frame = (now) => {
      raf = requestAnimationFrame(frame);
      const dt = Math.min(0.05, (now - last) / 1000);
      last = now;
      if (flat.matches && !pausedRef.current && game.S.phase === 'play') setPaused(true);
      if (!pausedRef.current && !flat.matches) game.update(dt);
      if (!renderer) return;
      ctx.setTransform(scale, 0, 0, scale, -view.x0 * scale, -view.y0 * scale);
      renderer.draw(ctx, game, calm);
      timeRef.current.textContent = clock(base + game.S.t);
      leftRef.current.textContent = game.S.waiting;
    };
    raf = requestAnimationFrame(frame);
    const hide = () => { if (document.hidden && game.S.phase === 'play') setPaused(true); };
    document.addEventListener('visibilitychange', hide);
    return () => { cancelAnimationFrame(raf); ro.disconnect(); document.removeEventListener('visibilitychange', hide); };
  }, [level, base]);

  const tap = (e) => {
    unlockSound();
    if (paused || phase !== 'play') return;
    const r = e.currentTarget.getBoundingClientRect();
    const v = viewRef.current;
    gameRef.current.tap(v.x0 + (e.clientX - r.left) / v.scale, v.y0 + (e.clientY - r.top) / v.scale);
  };
  const end = (won) => onEnd({ won, seconds: gameRef.current.S.t });
  const S = gameRef.current?.S;

  return (
    <div className="stage">
      <div className="board">
        <canvas ref={canvasRef} onPointerDown={tap} aria-label="遊戲畫面" />
        <div className="hud">
          <div className="hud-cell"><small>關卡</small><b>{level + 1}<em>/{total}</em></b></div>
          <div className="hud-cell"><small>時間</small><b ref={timeRef}>0:00</b></div>
          <div className="hud-cell"><small>候車</small><b ref={leftRef}>0</b></div>
        </div>
        <button className="icon at-left" aria-label="暫停" onClick={() => setPaused(true)} disabled={phase !== 'play'}><i className="i-pause" /></button>
        <button className="icon at-right" aria-label={mute ? '開啟音效' : '關閉音效'} onClick={() => { setMuted(!mute); setMute(!mute); }}><i className={mute ? 'i-mute' : 'i-sound'} /></button>
        {note && phase === 'play' && <p className="note" role="status">{note}</p>}
      </div>

      <div className="turn">把手機轉直再玩</div>
      {paused && phase === 'play' && (
        <div className="panel" role="dialog" aria-label="暫停">
          <h2>暫停</h2>
          <button className="btn main" onClick={() => setPaused(false)}>繼續</button>
          <button className="btn" onClick={onQuit}>離開</button>
        </div>
      )}
      {phase === 'won' && (
        <div className="panel" role="dialog" aria-label="過關">
          <h2>全員上車</h2>
          <p>這關用了 {S.t.toFixed(1)} 秒</p>
          <button className="btn main" onClick={() => end(true)}>{practice ? '回首頁' : level + 1 < total ? '下一關' : '看結果'}</button>
        </div>
      )}
      {phase === 'lost' && (
        <div className="panel" role="dialog" aria-label="塞住了">
          <h2>塞住了</h2>
          <p>車位全滿，輸送帶上沒有能上車的人。</p>
          {!S.rescued && <button className="btn main" onClick={() => { if (gameRef.current.rescue()) setPhase('play'); }}>加開一個車位</button>}
          <button className="btn" onClick={() => end(false)}>結束這局</button>
        </div>
      )}
    </div>
  );
}
