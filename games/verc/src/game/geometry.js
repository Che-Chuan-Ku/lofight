import { LOT, SIZES } from './constants.js';

export function corners(car, dist = 0, pad = 0) {
  const { len, wid } = SIZES[car.size];
  const c = Math.cos(car.a);
  const s = Math.sin(car.a);
  const x = car.x + c * dist;
  const y = car.y + s * dist;
  const hl = len / 2 + pad;
  const hw = wid / 2 + pad;
  return [[hl, hw], [hl, -hw], [-hl, -hw], [-hl, hw]].map(([u, v]) => [x + u * c - v * s, y + u * s + v * c]);
}

// Separating axis test for two convex quads.
export function overlap(A, B) {
  for (const P of [A, B]) {
    for (let i = 0; i < 2; i++) {
      const nx = P[i + 1][1] - P[i][1];
      const ny = P[i][0] - P[i + 1][0];
      let a0 = Infinity, a1 = -Infinity, b0 = Infinity, b1 = -Infinity;
      for (const [x, y] of A) { const d = x * nx + y * ny; if (d < a0) a0 = d; if (d > a1) a1 = d; }
      for (const [x, y] of B) { const d = x * nx + y * ny; if (d < b0) b0 = d; if (d > b1) b1 = d; }
      if (a1 <= b0 || b1 <= a0) return false;
    }
  }
  return true;
}

// Distance the car's centre travels before it is outside the lot.
export function exitDistance(car) {
  const c = Math.cos(car.a);
  const s = Math.sin(car.a);
  const m = 10;
  const tx = c > 1e-6 ? (LOT.x1 + m - car.x) / c : c < -1e-6 ? (LOT.x0 - m - car.x) / c : Infinity;
  const ty = s > 1e-6 ? (LOT.y1 + m - car.y) / s : s < -1e-6 ? (EXIT_TOP - car.y) / s : Infinity;
  return Math.max(0, Math.min(tx, ty));
}
const EXIT_TOP = LOT.y0 - 26;

// Drive straight ahead: null when the way out is clear, otherwise the free distance and the blocker.
export function firstBlock(car, others) {
  const max = exitDistance(car);
  const c = Math.cos(car.a);
  const s = Math.sin(car.a);
  const reach = SIZES[car.size].len / 2;
  let best = null;
  for (const o of others) {
    if (o === car) continue;
    const rx = o.x - car.x;
    const ry = o.y - car.y;
    const along = rx * c + ry * s;
    if (along < 0 || Math.abs(-rx * s + ry * c) > 56) continue;
    const box = corners(o, 0, -1);
    const from = Math.max(0, along - reach - 48);
    const to = Math.min(max, along + reach + 48, best ? best.dist : Infinity);
    for (let d = from; d <= to; d += 2) {
      if (overlap(corners(car, d, -1), box)) {
        if (!best || d < best.dist) best = { dist: Math.max(0, d - 2), by: o };
        break;
      }
    }
  }
  return best;
}
