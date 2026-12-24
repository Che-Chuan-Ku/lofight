import { BELT_WIDTH, COLORS, GATE_HALF, HOP_TIME, LANES, LANE_GAP, SIZES, SLOT_ANGLE, SLOT_Y } from './constants.js';
import { feeders, loop, PITCH } from './belt.js';

const hex = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
// amount < 0 darkens towards black, > 0 lightens towards white
const tint = (h, amount) => {
  const to = amount < 0 ? 0 : 255;
  const k = Math.abs(amount);
  return `rgb(${hex(h).map((v) => Math.round(v + (to - v) * k)).join(',')})`;
};
const canvas = (w, h, scale) => {
  const c = document.createElement('canvas');
  c.width = Math.ceil(w * scale);
  c.height = Math.ceil(h * scale);
  const g = c.getContext('2d');
  g.scale(scale, scale);
  return [c, g];
};
const rr = (g, x, y, w, h, r) => { g.beginPath(); g.roundRect(x, y, w, h, r); };

// view is the visible logical rectangle { x0, y0, w, h } (see view.js).
export function createRenderer(scale, view) {
  const carCache = new Map();
  const people = {};
  const BOX = 104;

  // Bodies are extruded: footprint layers stacked upwards, which reads as 2.5D at any heading.
  function carSprite(color, size, angle) {
    const step = Math.round((angle / (Math.PI * 2)) * 120);
    const key = `${color}${size}${((step % 120) + 120) % 120}`;
    if (carCache.has(key)) return carCache.get(key);
    const [c, g] = canvas(BOX, BOX, scale);
    const { len, wid } = SIZES[size];
    const base = COLORS[color];
    const L = len - 3;
    const B = wid - 3;
    const layer = (up, draw) => {
      g.save();
      g.translate(BOX / 2, BOX / 2 - up);
      g.rotate((step / 120) * Math.PI * 2);
      draw();
      g.restore();
    };
    layer(-3, () => { g.fillStyle = 'rgba(25,30,50,.22)'; rr(g, -L / 2 - 1, -B / 2, L + 2, B + 1, 7); g.fill(); });
    layer(0, () => {
      g.fillStyle = '#1c1f28';
      for (const x of [-L * 0.3, L * 0.3]) rr(g, x - 6, -B / 2 - 1, 12, B + 2, 3), g.fill();
    });
    for (let u = 1; u <= 5; u++) layer(u, () => { g.fillStyle = tint(base, -0.34 + u * 0.03); rr(g, -L / 2, -B / 2, L, B, 6); g.fill(); });
    // Cabin: buses are one long box, the small car has a bonnet and a boot.
    const front = size === 'S' ? L * 0.24 : L / 2 - 2;
    const back = size === 'S' ? -L * 0.4 : -L / 2 + 1;
    layer(5.5, () => { g.fillStyle = tint(base, -0.04); rr(g, -L / 2, -B / 2, L, B, 6); g.fill(); });
    for (let u = 6; u <= 10; u++) layer(u, () => { g.fillStyle = '#26304a'; rr(g, back, -B / 2 + 1, front - back, B - 2, 5); g.fill(); });
    layer(8, () => {
      g.fillStyle = tint(base, -0.2);
      const n = size === 'L' ? 4 : size === 'M' ? 3 : 1;
      for (let i = 1; i <= n; i++) { const x = back + ((front - back) * i) / (n + 1); g.fillRect(x - 1.4, -B / 2 + 0.6, 2.8, B - 1.2); }
    });
    for (let u = 11; u <= 12; u++) layer(u, () => { g.fillStyle = tint(base, u === 12 ? 0.1 : -0.08); rr(g, back, -B / 2 + 1, front - back, B - 2, 5); g.fill(); });
    layer(12, () => {
      g.fillStyle = tint(base, 0.34);
      rr(g, back + 4, -B / 2 + 3, front - back - 8, 2.4, 1.2); g.fill();
      // heading arrow
      const m = (front + back) / 2;
      const a = size === 'S' ? 9 : 13;
      g.strokeStyle = '#fff'; g.lineWidth = 3.4; g.lineCap = 'round'; g.lineJoin = 'round';
      g.shadowColor = 'rgba(0,0,0,.45)'; g.shadowBlur = 2 * scale;
      g.beginPath(); g.moveTo(m - a, 0.5); g.lineTo(m + a, 0.5);
      g.moveTo(m + a - 5.5, -4.6); g.lineTo(m + a, 0.5); g.lineTo(m + a - 5.5, 5.6); g.stroke();
    });
    layer(4, () => { g.fillStyle = '#fff3b8'; g.fillRect(L / 2 - 2, -B / 2 + 2.5, 2.4, 4); g.fillRect(L / 2 - 2, B / 2 - 6.5, 2.4, 4); });
    carCache.set(key, c);
    return c;
  }

  for (const [name, base] of Object.entries(COLORS)) {
    const [c, g] = canvas(24, 32, scale);
    g.fillStyle = tint(base, -0.42);
    rr(g, 7.2, 22, 4, 7.5, 2); g.fill(); rr(g, 12.8, 22, 4, 7.5, 2); g.fill();
    const body = g.createLinearGradient(5, 0, 19, 0);
    body.addColorStop(0, tint(base, -0.05)); body.addColorStop(1, tint(base, -0.32));
    g.fillStyle = body; rr(g, 5.4, 12, 13.2, 14.5, 6); g.fill();
    const head = g.createRadialGradient(9, 6.5, 1, 12, 9.5, 9);
    head.addColorStop(0, tint(base, 0.42)); head.addColorStop(0.45, base); head.addColorStop(1, tint(base, -0.26));
    g.fillStyle = head; g.beginPath(); g.arc(12, 9.6, 8.1, 0, 7); g.fill();
    people[name] = c;
  }
  const person = (g, color, x, y, s = 1) => g.drawImage(people[color], x - 12 * s, y - 24 * s, 24 * s, 32 * s);
  const car = (g, m, x = m.x, y = m.y, s = 1) => g.drawImage(carSprite(m.color, m.size, m.a), x - (BOX * s) / 2, y - (BOX * s) / 2, BOX * s, BOX * s);

  const trace = (g, path, from = 0, to = path.length) => {
    g.beginPath();
    for (let s = from; s <= to; s += 3) { const p = path.point(s); g.lineTo(p.x, p.y); }
  };

  let backdrop = null;
  let backdropSlots = 0;
  function drawBackdrop(count, slotPos) {
    const [c, g] = canvas(view.w, view.h, scale);
    const { x0, y0 } = view;
    const x1 = x0 + view.w;
    const y1 = y0 + view.h;
    g.translate(-x0, -y0);
    // plaza
    g.fillStyle = '#c3cad3'; g.fillRect(x0, y0, view.w, 530 - y0);
    g.strokeStyle = 'rgba(110,122,140,.28)'; g.lineWidth = 1.2;
    const k0 = Math.floor((y0 - 10) / 26);
    const left = Math.floor(x0 / 40) * 40;
    for (let k = k0, y = 10 + k0 * 26; y < 530; y += 26, k++) { g.beginPath(); g.moveTo(x0, y); g.lineTo(x1, y); g.stroke(); }
    for (let k = k0, y = 10 + k0 * 26; y < 530; y += 26, k++) for (let x = left + (k % 2 ? 0 : 20); x < x1; x += 40) { g.beginPath(); g.moveTo(x, y); g.lineTo(x, y + 26); g.stroke(); }
    // lot
    const lot = g.createLinearGradient(0, 530, 0, y1);
    lot.addColorStop(0, '#e9ecf1'); lot.addColorStop(1, '#d5dae2');
    g.fillStyle = lot; g.fillRect(x0, 526, view.w, y1 - 526);
    // road
    const road = () => { g.beginPath(); g.moveTo(x0 - 20, 452); g.lineTo(-10, 452); g.lineTo(78, 376); g.quadraticCurveTo(84, 371, 94, 371); g.lineTo(506, 371); g.quadraticCurveTo(516, 371, 522, 376); g.lineTo(610, 452); g.lineTo(x1 + 20, 452); g.lineTo(x1 + 20, 530); g.lineTo(x0 - 20, 530); g.closePath(); };
    g.lineJoin = 'round';
    road(); g.strokeStyle = 'rgba(40,48,70,.25)'; g.lineWidth = 16; g.stroke();
    road(); g.strokeStyle = '#f7f9fc'; g.lineWidth = 9; g.stroke();
    road(); g.fillStyle = '#6d7084'; g.fill();
    // belt
    g.lineCap = 'butt';
    const paths = [feeders[0], feeders[1], loop];
    const pass = (color, w, dy = 0) => { g.save(); g.translate(0, dy); g.strokeStyle = color; g.lineWidth = w; for (const p of paths) { trace(g, p); if (p === loop) g.closePath(); g.stroke(); } g.restore(); };
    pass('rgba(40,48,70,.28)', BELT_WIDTH + 14, 7);
    pass('#8d97a8', BELT_WIDTH + 13, 3);
    pass('#fbfcfe', BELT_WIDTH + 11);
    pass('#aab3c2', BELT_WIDTH + 4);
    pass('#55586d', BELT_WIDTH);
    // gate opening towards the road
    g.fillStyle = '#55586d';
    g.beginPath(); g.moveTo(300 - GATE_HALF - 6, 340); g.lineTo(300 + GATE_HALF + 6, 340); g.lineTo(300 + GATE_HALF + 14, 374); g.lineTo(300 - GATE_HALF - 14, 374); g.fill();
    g.fillStyle = '#f2c233';
    for (const x of [-GATE_HALF - 12, GATE_HALF + 6]) { rr(g, 300 + x, 346, 6, 26, 3); g.fill(); }
    // trees
    for (const [x, y] of [[26, 362], [574, 362], [52, 330], [548, 330]]) {
      g.fillStyle = 'rgba(40,48,70,.22)'; g.beginPath(); g.ellipse(x + 2, y + 13, 15, 7, 0, 0, 7); g.fill();
      g.fillStyle = '#79808f'; rr(g, x - 9, y + 2, 18, 12, 4); g.fill();
      g.fillStyle = '#6f9a2f'; g.beginPath(); g.arc(x, y - 4, 13, 0, 7); g.fill();
      g.fillStyle = '#9cc04a'; g.beginPath(); g.arc(x - 3, y - 8, 7.5, 0, 7); g.fill();
    }
    for (let i = 0; i < count; i++) {
      const p = slotPos(i);
      g.save(); g.translate(p.x, p.y); g.rotate(SLOT_ANGLE);
      rr(g, -21, -38, 42, 74, 12); g.fillStyle = '#565b74'; g.fill();
      g.strokeStyle = 'rgba(214,222,240,.75)'; g.lineWidth = 2; g.stroke();
      g.restore();
    }
    backdrop = c;
    backdropSlots = count;
  }

  function draw(ctx, game, calm = false) {
    const { S } = game;
    if (!backdrop || backdropSlots !== S.slots.length) drawBackdrop(S.slots.length, game.slotPos);
    ctx.drawImage(backdrop, view.x0, view.y0, backdrop.width / scale, backdrop.height / scale);

    // crowd, painted top to bottom so nearer people overlap farther ones
    const crowd = [];
    S.rows.forEach((row, i) => {
      if (!row) return;
      const s = game.rowS(i);
      for (let l = 0; l < LANES; l++) if (row.seats[l]) { const p = game.seatPos(s, l); crowd.push([p.y, p.x, row.color, i + l]); }
    });
    S.lines.forEach((line, side) => {
      const path = feeders[side];
      line.forEach((color, k) => {
        const s = path.length - 48 - (k + S.lineShift[side]) * PITCH;
        if (s < 0) return;
        const p = path.point(s);
        for (let l = 0; l < LANES; l++) { const o = (l - (LANES - 1) / 2) * LANE_GAP; crowd.push([p.y + p.tx * o, p.x - p.ty * o, color, k + l]); }
      });
    });
    crowd.sort((a, b) => a[0] - b[0]);
    for (const [y, x, color, seed] of crowd) person(ctx, color, x, y + (calm ? 0 : Math.sin(S.t * 13 + seed * 2.1) * 1.1));

    // parked and leaving cars
    const label = (m) => {
      const p = game.slotPos(m.slot);
      const y = SLOT_Y + 50;
      ctx.fillStyle = tint(COLORS[m.color], -0.12);
      rr(ctx, p.x - 20, y - 11, 40, 22, 6); ctx.fill();
      ctx.font = '900 16px "Noto Sans TC", sans-serif'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.strokeStyle = 'rgba(0,0,0,.45)'; ctx.lineWidth = 3; ctx.lineJoin = 'round';
      const n = String(m.cap - m.seated);
      ctx.strokeText(n, p.x, y + 1); ctx.fillStyle = '#fff'; ctx.fillText(n, p.x, y + 1);
    };
    for (const m of S.movers) if (m.state === 'parked') { car(ctx, m, m.x, m.y, 1 + m.pop * 0.1); label(m); }

    for (const c of S.cars.slice().sort((a, b) => a.y - b.y)) {
      let { x, y } = c;
      if (c.bump) {
        const { t, dist, by } = c.bump;
        if (by) { const k = t < 0.12 ? t / 0.12 : Math.max(0, 1 - (t - 0.12) / 0.22); x += Math.cos(c.a) * dist * k; y += Math.sin(c.a) * dist * k; } else x += Math.sin(t * 60) * 3 * (1 - t / 0.34);
      }
      car(ctx, c, x, y);
    }
    for (const m of S.movers) if (m.state !== 'parked') car(ctx, m);

    for (const h of S.hops) {
      const k = Math.min(1, h.t / HOP_TIME);
      const y = h.y0 + (h.to.y - 8 - h.y0) * k - Math.sin(k * Math.PI) * 34;
      person(ctx, h.color, h.x0 + (h.to.x - h.x0) * k, y, 1 - k * 0.3);
    }
    for (const f of S.fx) {
      const k = f.t / f.life;
      ctx.globalAlpha = 1 - k * k;
      if (f.kind === 'smoke') { ctx.fillStyle = '#fff'; ctx.beginPath(); ctx.arc(f.x, f.y, f.r * (0.6 + k), 0, 7); ctx.fill(); }
      else if (f.kind === 'star') {
        ctx.fillStyle = '#fff'; ctx.beginPath();
        for (let i = 0; i < 16; i++) { const a = (i / 16) * Math.PI * 2; const r = f.r * (i % 2 ? 0.4 : 1) * (0.5 + k); ctx.lineTo(f.x + Math.cos(a) * r, f.y + Math.sin(a) * r); }
        ctx.fill();
      } else if (!calm) { ctx.save(); ctx.translate(f.x, f.y); ctx.rotate(f.t * 9 + f.hue); ctx.fillStyle = `hsl(${f.hue} 95% 58%)`; ctx.fillRect(-f.r, -f.r / 2, f.r * 2, f.r); ctx.restore(); }
      ctx.globalAlpha = 1;
    }
  }
  return { draw };
}
