import {
  BELT_SPEED, BOARD_RATE, CAR_SPEED, EXIT_Y, FAIL_GRACE, GATE_HALF, H, HOP_TIME, LANES, LANE_GAP, LOT,
  ROAD_Y, SIZES, SLOT_ANGLE, SLOT_BONUS, SLOT_Y, W,
} from './constants.js';
import { feeders, loop, MERGE_S, PITCH, ROWS } from './belt.js';
import { exitDistance, firstBlock } from './geometry.js';
import { buildLevel } from './levels.js';

const mod = (v, m) => ((v % m) + m) % m;
const FEEDER_SHOWN = 14;

export function slotX(i, count) {
  const gap = Math.min(76, 460 / (count - 1));
  return W / 2 + (i - (count - 1) / 2) * gap;
}

// Pure game state for one level. No DOM, no timers: call update(dt) and tap(x, y).
// onEvent(name, data) reports moments the UI or the sound layer cares about.
export function createGame(levelIndex, onEvent = () => {}) {
  const level = buildLevel(levelIndex);
  const S = {
    level,
    phase: 'play',            // play | won | lost
    t: 0,
    offset: 0,
    cars: level.cars.map((c) => ({ ...c, bump: null })),
    movers: [],               // cars driving to a slot or away
    slots: Array.from({ length: level.slots }, () => null),
    rows: Array.from({ length: ROWS }, () => null),
    lines: [[], []],          // the two visible side queues
    lineShift: [0, 0],
    hops: [],
    fx: [],
    waiting: 0,               // passengers not yet seated
    total: 0,
    deadlock: 0,
    rescued: false,
  };
  S.total = level.queue.length * LANES;
  S.waiting = S.total;

  let next = 0;
  const makeRow = (color) => ({ color, seats: Array(LANES).fill(true), n: LANES });
  for (let i = 0; i < ROWS && next < level.queue.length; i++) {
    // Fill from the gate backwards so the first passengers of the queue arrive first.
    S.rows[ROWS - 1 - i] = makeRow(level.queue[next++]);
  }
  const refill = () => {
    // Alternate between the sides so both queues hold the globally next rows.
    while (next < level.queue.length) {
      const side = S.lines[0].length <= S.lines[1].length ? 0 : 1;
      if (S.lines[side].length >= FEEDER_SHOWN) break;
      S.lines[side].push(level.queue[next++]);
    }
  };
  refill();

  // Laid out once per change of slot count.
  const slotPos = (i) => ({ x: slotX(i, S.slots.length), y: SLOT_Y });
  const rowS = (i) => mod(i * PITCH + S.offset, loop.length);
  const seatPos = (s, lane) => {
    const p = loop.point(s);
    const o = (lane - (LANES - 1) / 2) * LANE_GAP;
    return { x: p.x - p.ty * o, y: p.y + p.tx * o };
  };

  function pathToSlot(car, i) {
    const d = exitDistance(car);
    const out = { x: car.x + Math.cos(car.a) * d, y: car.y + Math.sin(car.a) * d };
    const pts = [{ x: car.x, y: car.y }, out];
    const sx = slotX(i, S.slots.length);
    if (out.y > EXIT_Y + 4) {
      let side = out.x < W / 2 ? LOT.x0 - 14 : LOT.x1 + 14;
      if (out.y > LOT.y1) pts.push({ x: side, y: LOT.y1 + 12 });
      else side = out.x;
      pts.push({ x: side, y: EXIT_Y });
    }
    pts.push({ x: sx + 14, y: EXIT_Y }, { x: sx + 14, y: ROAD_Y }, { x: sx, y: SLOT_Y });
    return pts;
  }

  function hitCar(x, y) {
    let best = null;
    let bd = Infinity;
    for (const c of S.cars) {
      const { len, wid } = SIZES[c.size];
      const dx = x - c.x;
      const dy = y - (c.y - 5); // bodies are drawn slightly above their footprint
      const u = Math.abs(dx * Math.cos(c.a) + dy * Math.sin(c.a)) - len / 2;
      const v = Math.abs(-dx * Math.sin(c.a) + dy * Math.cos(c.a)) - wid / 2;
      const d = Math.max(u, v);
      if (d < 9 && d < bd) { bd = d; best = c; }
    }
    return best;
  }

  function sendCar(car) {
    if (S.phase !== 'play' || car.bump) return false;
    const block = firstBlock(car, S.cars);
    if (block) {
      car.bump = { t: 0, dist: block.dist, hit: false, by: block.by };
      onEvent('blocked');
      return false;
    }
    const slot = S.slots.indexOf(null);
    if (slot < 0) {
      car.bump = { t: 0, dist: 0, hit: true, by: null };
      onEvent('full');
      return false;
    }
    S.cars.splice(S.cars.indexOf(car), 1);
    const m = { ...car, seated: 0, reserved: 0, cap: SIZES[car.size].cap, slot, state: 'coming', pts: pathToSlot(car, slot), leg: 0, puff: 0, budget: 0, pop: 0 };
    S.slots[slot] = m;
    S.movers.push(m);
    onEvent('go');
    return true;
  }

  function drive(m, dt) {
    let left = CAR_SPEED * dt;
    while (left > 0 && m.leg < m.pts.length - 1) {
      const to = m.pts[m.leg + 1];
      const dx = to.x - m.x;
      const dy = to.y - m.y;
      const d = Math.hypot(dx, dy);
      if (d > 1) {
        let da = Math.atan2(dy, dx) - m.a;
        da = Math.atan2(Math.sin(da), Math.cos(da));
        m.a += da * Math.min(1, dt * 22);
      }
      if (d <= left) { m.x = to.x; m.y = to.y; m.leg++; left -= d; } else {
        m.x += (dx / d) * left; m.y += (dy / d) * left; left = 0;
      }
    }
    m.puff -= dt;
    if (m.puff <= 0) {
      m.puff = 0.045;
      S.fx.push({ kind: 'smoke', x: m.x - Math.cos(m.a) * 28, y: m.y - Math.sin(m.a) * 28, vx: 0, vy: -8, t: 0, life: 0.45, r: 6 });
    }
    return m.leg >= m.pts.length - 1;
  }

  const burst = (x, y) => {
    for (let i = 0; i < 26; i++) {
      const a = Math.random() * Math.PI * 2;
      const v = 60 + Math.random() * 190;
      S.fx.push({ kind: 'bit', x, y, vx: Math.cos(a) * v, vy: Math.sin(a) * v - 130, t: 0, life: 0.9, hue: Math.floor(Math.random() * 360), r: 3 + Math.random() * 3 });
    }
  };

  function moveBelt(dt) {
    const step = BELT_SPEED * dt;
    for (let side = 0; side < 2; side++) {
      S.lineShift[side] = Math.max(0, S.lineShift[side] - step / PITCH);
    }
    for (let i = 0; i < ROWS; i++) {
      if (S.rows[i]) continue;
      const s = rowS(i);
      for (let side = 0; side < 2; side++) {
        const gap = mod(MERGE_S[side] - s, loop.length);
        if (gap < step && S.lines[side].length) {
          S.rows[i] = makeRow(S.lines[side].shift());
          S.lineShift[side] += 1;
          refill();
          break;
        }
      }
    }
    S.offset = mod(S.offset + step, loop.length);
  }

  function board(dt) {
    const parked = S.slots.filter((m) => m && m.state === 'parked');
    for (const m of parked) m.budget = Math.min(2, m.budget + BOARD_RATE * dt);
    if (!parked.length) return;
    for (let i = 0; i < ROWS; i++) {
      const row = S.rows[i];
      if (!row) continue;
      const s = rowS(i);
      const d = Math.min(s, loop.length - s); // the gate sits at s = 0
      if (d > GATE_HALF) continue;
      for (let lane = LANES - 1; lane >= 0; lane--) {
        if (!row.seats[lane]) continue;
        // Prefer the car closest to leaving, so slots free up sooner.
        const m = parked
          .filter((c) => c.color === row.color && c.budget >= 1 && c.reserved < c.cap)
          .sort((a, b) => (a.cap - a.reserved) - (b.cap - b.reserved))[0];
        if (!m) break;
        m.budget -= 1;
        m.reserved += 1;
        row.seats[lane] = false;
        row.n -= 1;
        const from = seatPos(s, lane);
        S.hops.push({ color: row.color, x0: from.x, y0: from.y, to: m, t: 0 });
      }
      if (!row.n) S.rows[i] = null;
    }
  }

  function checkEnd(dt) {
    if (!S.waiting && !S.cars.length && S.slots.every((m) => !m)) {
      S.phase = 'won';
      onEvent('won');
      return;
    }
    const full = S.slots.every((m) => m && m.state === 'parked');
    const queued = S.lines[0].length + S.lines[1].length > 0;
    const settled = S.rows.every(Boolean) || !queued;
    const useful = full && S.rows.some((r) => r && S.slots.some((m) => m.color === r.color && m.reserved < m.cap));
    S.deadlock = full && settled && !useful && !S.hops.length ? S.deadlock + dt : 0;
    if (S.deadlock > FAIL_GRACE) {
      S.phase = 'lost';
      onEvent('lost');
    }
  }

  function update(dt) {
    for (const f of S.fx) {
      f.t += dt; f.x += f.vx * dt; f.y += f.vy * dt;
      if (f.kind === 'bit') f.vy += 420 * dt;
    }
    S.fx = S.fx.filter((f) => f.t < f.life);
    if (S.phase === 'lost') return;
    if (S.phase === 'play') S.t += dt;

    for (const c of S.cars) {
      const b = c.bump;
      if (!b) continue;
      b.t += dt;
      if (!b.hit && b.t >= 0.12) {
        b.hit = true;
        const r = SIZES[c.size].len / 2 + b.dist;
        S.fx.push({ kind: 'star', x: c.x + Math.cos(c.a) * r, y: c.y + Math.sin(c.a) * r, vx: 0, vy: 0, t: 0, life: 0.28, r: 26 });
        onEvent('bump');
      }
      if (b.t > 0.34) c.bump = null;
    }

    for (const m of S.movers) {
      if (m.pop > 0) m.pop = Math.max(0, m.pop - dt * 6);
      if (m.state === 'coming' && drive(m, dt)) {
        m.state = 'parked';
        m.a = -Math.PI / 2 + SLOT_ANGLE;
        onEvent('park');
      } else if (m.state === 'leaving' && drive(m, dt)) m.state = 'gone';
    }
    S.movers = S.movers.filter((m) => m.state !== 'gone');

    moveBelt(dt);
    board(dt);

    for (const h of S.hops) {
      h.t += dt;
      if (h.t < HOP_TIME) continue;
      const m = h.to;
      m.seated += 1;
      m.pop = 1;
      S.waiting -= 1;
      onEvent('seat');
      if (m.seated === m.cap) {
        burst(m.x, m.y - 10);
        m.state = 'leaving';
        S.slots[m.slot] = null;
        m.leg = 0;
        m.pts = [{ x: m.x, y: m.y }, { x: m.x + 14, y: ROAD_Y }, { x: W + 200, y: ROAD_Y }];
        onEvent('depart');
      }
    }
    S.hops = S.hops.filter((h) => h.t < HOP_TIME);
    if (S.phase === 'play') checkEnd(dt);
  }

  // One-time rescue after a loss: an additional slot opens and play continues.
  function rescue() {
    if (S.phase !== 'lost' || S.rescued) return false;
    S.rescued = true;
    for (let i = 0; i < SLOT_BONUS; i++) S.slots.push(null);
    S.slots.forEach((m, i) => {
      if (!m) return;
      const p = slotPos(i);
      m.x = p.x; m.y = p.y;
    });
    S.deadlock = 0;
    S.phase = 'play';
    return true;
  }

  // Which car an attentive player would send: free to leave and with enough unclaimed people of its colour on the
  // belt. Null means wait. Used by the tests; could back a hint button later.
  function suggest() {
    if (!S.slots.includes(null)) return null;
    const need = {};
    for (const r of S.rows) if (r) need[r.color] = (need[r.color] || 0) + r.n;
    for (const m of S.slots) if (m) need[m.color] = (need[m.color] || 0) - (m.cap - m.reserved);
    let best = null;
    for (const c of S.cars) {
      const n = need[c.color] || 0;
      if (n >= 8 && (!best || n > need[best.color]) && !firstBlock(c, S.cars)) best = c;
    }
    if (best) return best.id;
    // Nobody free is wanted: dig one car out while a spare slot remains.
    if (S.slots.filter((m) => !m).length < 2) return null;
    const free = S.cars.find((c) => !firstBlock(c, S.cars));
    return free ? free.id : null;
  }

  return {
    S, update, suggest, rescue, rowS, seatPos, slotPos,
    tap(x, y) { const c = y > EXIT_Y && y < H ? hitCar(x, y) : null; return c ? sendCar(c) : false; },
    sendById(id) { const c = S.cars.find((k) => k.id === id); return c ? sendCar(c) : false; },
    canLeave: (c) => !firstBlock(c, S.cars),
    feeders,
  };
}
