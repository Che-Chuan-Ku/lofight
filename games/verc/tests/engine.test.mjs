import test from 'node:test';
import assert from 'node:assert/strict';
import { createGame } from '../src/game/engine.js';
import { buildLevel, LEVELS } from '../src/game/levels.js';
import { LANES, SIZES } from '../src/game/constants.js';
import { corners, overlap } from '../src/game/geometry.js';

const DT = 1 / 60;
const seated = (S) => S.movers.reduce((n, m) => n + m.seated, 0);

// Plays a level by sending cars with `choose` whenever a slot is free.
function play(index, choose, limit = 900) {
  let result = null;
  const g = createGame(index, (e) => { if (e === 'won' || e === 'lost') result = e; });
  while (!result && g.S.t < limit) {
    if (g.S.slots.includes(null)) { const id = choose(g); if (id != null) g.sendById(id); }
    g.update(DT);
  }
  return { result, g };
}

LEVELS.forEach((def, i) => {
  test(`level ${i + 1} ${def.name}: seats match passengers, no overlapping cars`, () => {
    const L = buildLevel(i);
    const need = {};
    L.queue.forEach((c) => { need[c] = (need[c] || 0) + LANES; });
    L.cars.forEach((c) => { need[c.color] -= SIZES[c.size].cap; });
    assert.ok(Object.values(need).every((n) => n === 0));
    L.cars.forEach((a, x) => L.cars.slice(x + 1).forEach((b) => assert.ok(!overlap(corners(a, 0, -0.5), corners(b, 0, -0.5)))));
  });

  test(`level ${i + 1} ${def.name}: the intended order wins`, (t) => {
    const order = buildLevel(i).order.slice();
    const { result, g } = play(i, () => order.shift());
    t.diagnostic(`cars ${g.S.level.cars.length}, passengers ${g.S.total}, ${g.S.t.toFixed(1)}s`);
    assert.equal(result, 'won');
    assert.equal(g.S.waiting, 0);
  });

  test(`level ${i + 1} ${def.name}: attentive play wins at any pace`, (t) => {
    const times = [];
    for (const pace of [0, 0.15, 0.3, 0.5, 0.8, 1.2, 2]) {
      let wait = 0;
      const { result, g } = play(i, (k) => { wait += DT; if (wait < pace) return null; wait = 0; return k.suggest(); });
      assert.equal(result, 'won', `pace ${pace}`);
      times.push(g.S.t.toFixed(0));
    }
    t.diagnostic(`seconds by pace ${times.join(' ')}`);
  });

  test(`level ${i + 1} ${def.name}: careless play`, (t) => {
    let won = 0;
    for (let k = 0; k < 20; k++) {
      let seed = k + 1;
      const rnd = () => { seed = (seed * 16807) % 2147483647; return seed / 2147483647; };
      const { result } = play(i, (g) => {
        const free = g.S.cars.filter((c) => g.canLeave(c));
        return free.length ? free[Math.floor(rnd() * free.length)].id : null;
      });
      assert.ok(result, 'a level must always end');
      if (result === 'won') won++;
    }
    t.diagnostic(`random play wins ${won}/20`);
  });
});

test('passengers are conserved', () => {
  const g = createGame(1);
  const order = g.S.level.order.slice();
  let gone = 0;
  for (let i = 0; i < 60 * 40; i++) {
    if (g.S.slots.includes(null)) g.sendById(order.shift());
    const before = g.S.movers.slice();
    g.update(DT);
    before.filter((m) => !g.S.movers.includes(m)).forEach((m) => { gone += m.seated; });
    assert.equal(g.S.waiting + seated(g.S) + gone, g.S.total);
  }
});

test('blocked car stays, and rescue adds one slot only once', () => {
  const g = createGame(0);
  const stuck = g.S.cars.find((c) => !g.canLeave(c));
  const n = g.S.cars.length;
  assert.equal(g.sendById(stuck.id), false);
  assert.equal(g.S.cars.length, n);
  g.S.phase = 'lost';
  assert.equal(g.rescue(), true);
  assert.equal(g.S.slots.length, 7);
  g.S.phase = 'lost';
  assert.equal(g.rescue(), false);
});
