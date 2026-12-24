import { ROW_GAP } from './constants.js';

// Heart-shaped loop. Travel is clockwise on screen: bottom -> left -> dip -> right -> bottom.
const LOOP = [
  [300, 324], [205, 303], [137, 243], [110, 168], [132, 104], [188, 84], [246, 118],
  [300, 146],
  [354, 118], [412, 84], [468, 104], [490, 168], [463, 243], [395, 303],
];
const LEFT = [[-150, 28], [-90, 58], [-30, 88], [40, 112], [112, 134]];

function catmull(p0, p1, p2, p3, t) {
  const f = (a, b, c, d) => 0.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t * t * t);
  return [f(p0[0], p1[0], p2[0], p3[0]), f(p0[1], p1[1], p2[1], p3[1])];
}

function buildPath(pts, closed) {
  const n = pts.length;
  const at = (i) => (closed ? pts[(i + n) % n] : pts[Math.max(0, Math.min(n - 1, i))]);
  const raw = [];
  for (let i = 0; i < (closed ? n : n - 1); i++) {
    for (let k = 0; k < 40; k++) raw.push(catmull(at(i - 1), at(i), at(i + 1), at(i + 2), k / 40));
  }
  raw.push(closed ? raw[0] : pts[n - 1]);
  const cum = [0];
  for (let i = 1; i < raw.length; i++) cum.push(cum[i - 1] + Math.hypot(raw[i][0] - raw[i - 1][0], raw[i][1] - raw[i - 1][1]));
  const length = cum[cum.length - 1];
  const point = (sIn) => {
    const s = closed ? ((sIn % length) + length) % length : Math.max(0, Math.min(length, sIn));
    let lo = 0;
    let hi = cum.length - 1;
    while (hi - lo > 1) {
      const mid = (lo + hi) >> 1;
      if (cum[mid] <= s) lo = mid; else hi = mid;
    }
    const f = (s - cum[lo]) / (cum[hi] - cum[lo] || 1);
    const dx = raw[hi][0] - raw[lo][0];
    const dy = raw[hi][1] - raw[lo][1];
    const d = Math.hypot(dx, dy) || 1;
    return { x: raw[lo][0] + dx * f, y: raw[lo][1] + dy * f, tx: dx / d, ty: dy / d };
  };
  return { raw, length, point };
}

export const loop = buildPath(LOOP, true);
export const ROWS = Math.floor(loop.length / ROW_GAP);
export const PITCH = loop.length / ROWS;       // exact spacing so rows close the loop
export const feeders = [
  buildPath(LEFT, false),
  buildPath(LEFT.map(([x, y]) => [600 - x, y]), false),
];

function nearestS(x, y) {
  let best = 0;
  let bd = Infinity;
  for (let s = 0; s < loop.length; s += 1) {
    const p = loop.point(s);
    const d = Math.hypot(p.x - x, p.y - y);
    if (d < bd) { bd = d; best = s; }
  }
  return best;
}
// Where each side queue joins the loop.
export const MERGE_S = [nearestS(112, 134), nearestS(488, 134)];
