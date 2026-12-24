// Tiny synthesised effects; nothing to download.
let ac = null;
let muted = false;
try { muted = localStorage.getItem('verc.muted') === '1'; } catch { /* storage blocked */ }
export const isMuted = () => muted;
export function setMuted(v) { muted = v; try { localStorage.setItem('verc.muted', v ? '1' : '0'); } catch { /* storage blocked */ } }
export function unlockSound() {
  try { ac = ac || new (window.AudioContext || window.webkitAudioContext)(); ac.resume(); } catch { ac = null; }
}
function tone(freq, to, time, type = 'sine', vol = 0.08, delay = 0) {
  if (muted || !ac) return;
  const t = ac.currentTime + delay;
  const o = ac.createOscillator();
  const g = ac.createGain();
  o.type = type;
  o.frequency.setValueAtTime(freq, t);
  o.frequency.exponentialRampToValueAtTime(to, t + time);
  g.gain.setValueAtTime(vol, t);
  g.gain.exponentialRampToValueAtTime(0.0001, t + time);
  o.connect(g).connect(ac.destination);
  o.start(t);
  o.stop(t + time);
}
let lastSeat = 0;
export function play(name) {
  if (name === 'seat') {
    const now = performance.now();
    if (now - lastSeat < 45) return;
    lastSeat = now;
    tone(620 + Math.random() * 160, 900, 0.07, 'sine', 0.035);
  } else if (name === 'go') tone(120, 260, 0.22, 'sawtooth', 0.04);
  else if (name === 'bump') tone(150, 55, 0.16, 'square', 0.06);
  else if (name === 'full') tone(220, 160, 0.18, 'square', 0.05);
  else if (name === 'depart') [523, 659, 784].forEach((f, i) => tone(f, f * 1.01, 0.16, 'triangle', 0.08, i * 0.06));
  else if (name === 'won') [523, 659, 784, 1047].forEach((f, i) => tone(f, f, 0.3, 'triangle', 0.1, i * 0.11));
  else if (name === 'lost') [330, 262, 196].forEach((f, i) => tone(f, f * 0.96, 0.32, 'triangle', 0.1, i * 0.16));
}
