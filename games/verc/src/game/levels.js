import { COLOR_KEYS, LANES, LOT, SIZES, SLOT_COUNT } from './constants.js';
import { RUSH } from './layout-rush.js';
import { corners, firstBlock, overlap } from './geometry.js';

export function rng(seed) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const CX = 300;
const CY = 862;
const Q = Math.PI / 2;

// --- layout pieces: each returns car footprints; direction may be flipped later ---
const row = (x, y, sizes, a = 0, gap = 3) => {
  const total = sizes.reduce((n, s) => n + SIZES[s].len + gap, -gap);
  let u = -total / 2;
  return sizes.map((size) => {
    const c = u + SIZES[size].len / 2;
    u += SIZES[size].len + gap;
    return { x: x + Math.cos(a) * c, y: y + Math.sin(a) * c, a, size };
  });
};
const ring = (r, n, size, { tangent = true, from = 0, cx = CX, cy = CY, squash = 1 } = {}) =>
  Array.from({ length: n }, (_, i) => {
    const t = from + (i / n) * Math.PI * 2;
    const px = Math.cos(t) * r;
    const py = Math.sin(t) * r * squash;
    return { x: cx + px, y: cy + py, a: tangent ? Math.atan2(Math.cos(t) * squash, -Math.sin(t)) : Math.atan2(py, px), size };
  });
const grid = (cx, cy, cols, rows, size, a) => {
  const { len, wid } = SIZES[size];
  const out = [];
  for (let i = 0; i < cols; i++) {
    for (let j = 0; j < rows; j++) {
      const u = (i - (cols - 1) / 2) * (len + 4);
      const v = (j - (rows - 1) / 2) * (wid + 8);
      out.push({ x: cx + u * Math.cos(a) - v * Math.sin(a), y: cy + u * Math.sin(a) + v * Math.cos(a), a, size });
    }
  }
  return out;
};

// colors: how many colours; live: colours in demand at once; wave: cars per colour change; mix: how many cars' passengers are interleaved in the queue. Values were tuned with bots, see tests/engine.test.mjs.
export const LEVELS = [
  { name: '圓環', seed: 23, colors: 5, mix: 3, live: 3, wave: 3, slots: 6, build: () => [
    ...ring(205, 16, 'M'), ...ring(122, 8, 'M'), ...grid(CX, CY, 2, 2, 'S', -0.7)] },
  { name: '對角線', seed: 23, colors: 7, mix: 3, live: 3, wave: 7, slots: 6, build: () => [
    ...grid(CX, CY, 4, 4, 'M', -0.62), ...row(CX, 632, ['L', 'M', 'L']), ...row(CX, 1100, ['L', 'M', 'L']),
    ...row(66, CY, ['M', 'L', 'M', 'L'], Q), ...row(534, CY, ['L', 'M', 'L', 'M'], Q)] },
  { name: '雙圈', seed: 11, colors: 8, mix: 3, live: 3, wave: 7, slots: 5, build: () => [
    ...ring(98, 7, 'S', { cx: 182, cy: 775 }), ...ring(98, 7, 'S', { cx: 418, cy: 949 }),
    ...grid(182, 775, 1, 2, 'S', 0.5), ...grid(418, 949, 1, 2, 'S', 0.5),
    ...grid(434, 748, 2, 5, 'M', 0.25), ...grid(166, 976, 2, 5, 'M', 0.25),
    ...row(CX, 612, ['M', 'L', 'S', 'L', 'M']), ...row(CX, 1122, ['L', 'S', 'M', 'S', 'L'])] },
  { name: '死結', seed: 23, colors: 8, mix: 3, live: 3, wave: 7, slots: 5, build: () => [
    ...row(CX, 606, ['M', 'M', 'L', 'M', 'M', 'L']), ...row(CX, 640, ['S', 'L', 'M', 'S', 'M', 'L']),
    ...row(CX, 1092, ['L', 'M', 'S', 'M', 'L', 'S']), ...row(CX, 1126, ['M', 'L', 'M', 'M', 'L', 'M']),
    ...row(58, CY, ['M', 'L', 'M', 'L', 'M'], Q), ...row(94, CY, ['S', 'M', 'S', 'M', 'S'], Q),
    ...row(542, CY, ['L', 'M', 'L', 'M', 'M'], Q), ...row(506, CY, ['M', 'S', 'M', 'S', 'S'], Q),
    ...ring(152, 13, 'M', { squash: 1.12 }), ...ring(88, 7, 'S'), ...row(CX, CY, ['S'], 0.8)] },
  // Headings and colours are part of this layout, so nothing is turned or recoloured.
  { name: '尖峰', seed: 17, colors: 9, mix: 2, live: 3, wave: 7, slots: 5, fixed: true, build: () =>
    RUSH.map(([x, y, deg, size, color]) => ({ x, y, a: (deg * Math.PI) / 180, size, color })) },
];

const inLot = (c) => corners(c).every(([x, y]) => x > LOT.x0 - 12 && x < LOT.x1 + 12 && y > LOT.y0 - 2 && y < LOT.y1 + 2);

// Decide headings by taking the lot apart: a car gets a heading that is clear at the moment it leaves,
// so at least one full departure order always exists. Rings can lock up; then one car is turned or dropped.
function orient(cars, rand) {
  const left = cars.slice();
  const order = [];
  const clear = (c, a) => !firstBlock({ ...c, a }, left.filter((o) => o !== c));
  while (left.length) {
    const start = Math.floor(rand() * left.length);
    let done = false;
    for (let k = 0; k < left.length && !done; k++) {
      const c = left[(start + k) % left.length];
      const open = [c.a, c.a + Math.PI].filter((a) => clear(c, a));
      if (!open.length) continue;
      c.a = open[Math.floor(rand() * open.length)];
      order.push(c);
      left.splice(left.indexOf(c), 1);
      done = true;
    }
    if (done) continue;
    const c = left[start];
    const turned = { ...c, a: c.a + Q };
    const others = [...left, ...order].filter((o) => o !== c);
    if (!c.turned && inLot(turned) && !others.some((o) => overlap(corners(turned, 0, -0.5), corners(o, 0, -0.5)))) {
      c.a = turned.a;
      c.turned = true;
    } else {
      left.splice(start, 1);
      cars.splice(cars.indexOf(c), 1);
    }
  }
  return order;
}

export function buildLevel(index) {
  const def = LEVELS[index];
  const rand = rng(def.seed);
  const pick = (arr) => arr[Math.floor(rand() * arr.length)];

  // Keep only footprints that fit and do not collide.
  const cars = def.fixed ? def.build() : [];
  for (const c of def.fixed ? [] : def.build()) {
    if (inLot(c) && !cars.some((o) => overlap(corners(c, 0, -0.5), corners(o, 0, -0.5)))) {
      cars.push({ ...c });
    }
  }
  if (!def.fixed) orient(cars, rand);

  // A mixed but valid departure order: any currently free car may be next.
  const left = cars.slice();
  const order = [];
  while (left.length) {
    const free = left.filter((c) => !firstBlock(c, left));
    const c = pick(free);
    order.push(c);
    left.splice(left.indexOf(c), 1);
  }

  // Colours come in waves: at any time only `live` colours are in demand, so sending whatever is free
  // fills the slots with cars nobody on the belt needs yet.
  const palette = COLOR_KEYS.slice(0, def.colors);
  const recent = palette.slice().sort(() => rand() - 0.5);
  order.forEach((c, i) => {
    if (i && i % def.wave === 0) recent.push(recent.shift());
    if (!def.fixed) c.color = recent[Math.floor(rand() * def.live)];
  });
  cars.forEach((c, i) => { c.id = i; });

  // Passenger rows follow the departure order, interleaving `mix` cars at a time in chunks.
  const queue = [];
  const pending = order.map((c) => ({ color: c.color, rows: SIZES[c.size].cap / LANES }));
  while (pending.length) {
    const p = pending[Math.floor(rand() * Math.min(def.mix, pending.length))];
    const n = Math.min(p.rows, 2 + Math.floor(rand() * 4));
    for (let i = 0; i < n; i++) queue.push(p.color);
    p.rows -= n;
    if (!p.rows) pending.splice(pending.indexOf(p), 1);
  }
  return { index, name: def.name, slots: def.slots || SLOT_COUNT, cars, order: order.map((c) => c.id), queue };
}
