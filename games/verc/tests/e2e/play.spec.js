import { expect, test } from '@playwright/test';

const shot = (page, name) => page.screenshot({ path: `test-results/shots/${name}.png` });

// Real taps on the canvas for one car.
async function tapCar(page, id) {
  const p = await page.evaluate((carId) => {
    const c = window.__game.S.cars.find((k) => k.id === carId);
    const r = document.querySelector('canvas').getBoundingClientRect();
    const v = window.__view;
    return c && { x: r.left + (c.x - v.x0) * v.scale, y: r.top + (c.y - 5 - v.y0) * v.scale };
  }, id);
  if (p) await page.touchscreen.tap(p.x, p.y);
}

test('full run: five levels, settlement and leaderboard', async ({ page }) => {
  const errors = [];
  page.on('pageerror', (e) => errors.push(e.message));
  await page.goto('/verc/');
  await shot(page, 'home');
  await page.getByRole('button', { name: '出車' }).click();
  for (let level = 0; level < 5; level++) {
    await page.waitForFunction((l) => window.__game?.S.level.index === l && window.__game.S.phase === 'play', level);
    await shot(page, `level${level + 1}-start`);
    let sent = 0;
    for (;;) {
      const next = await (await page.waitForFunction(() => {
        const g = window.__game;
        if (g.S.phase !== 'play') return { phase: g.S.phase };
        const id = g.suggest();
        return id == null ? null : { id };
      }, null, { timeout: 120000, polling: 100 })).jsonValue();
      if (next.phase) { expect(next.phase).toBe('won'); break; }
      await tapCar(page, next.id);
      await expect.poll(() => page.evaluate((c) => window.__game.S.cars.some((k) => k.id === c), next.id)).toBe(false);
      if (++sent === 6) { await page.waitForTimeout(700); await shot(page, `level${level + 1}-mid`); }
    }
    await expect(page.getByRole('dialog', { name: '過關' })).toBeVisible({ timeout: 120000 });
    await page.getByRole('button', { name: level < 4 ? '下一關' : '看結果' }).click();
  }
  await expect(page.getByText('獲得 100 金幣')).toBeVisible();
  await shot(page, 'result');
  await page.getByRole('button', { name: '排行榜' }).click();
  await expect(page.getByText('全線淨空')).toBeVisible();
  await shot(page, 'board');
  expect(errors).toEqual([]);
});

test('jam: loss, one rescue, then a settled loss', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('verc.best.v2', JSON.stringify({ 0: 1, 1: 1, 2: 1, 3: 1, 4: 1 })));
  await page.goto('/verc/');
  await page.getByRole('button', { name: /尖峰/ }).click();
  await page.waitForFunction(() => window.__game);
  // Fill the slots with cars the belt needs least until it jams.
  const jam = () => page.evaluate(() => new Promise((done) => {
    const timer = setInterval(() => {
      const g = window.__game;
      if (g.S.phase !== 'play') { clearInterval(timer); done(g.S.phase); return; }
      if (!g.S.slots.includes(null)) return;
      const need = {};
      g.S.rows.forEach((r) => { if (r) need[r.color] = (need[r.color] || 0) + 1; });
      const c = g.S.cars.filter(g.canLeave).sort((a, b) => (need[a.color] || 0) - (need[b.color] || 0))[0];
      if (c) g.sendById(c.id);
    }, 60);
  }));
  expect(await jam()).toBe('lost');
  await shot(page, 'lost');
  await page.getByRole('button', { name: '加開一個車位' }).click();
  expect(await page.evaluate(() => window.__game.S.slots.length)).toBe(6);
  await page.waitForTimeout(300);
  await shot(page, 'rescued');
});

test('practice returns home, sideways phone pauses, idling does not raise a loss', async ({ page }) => {
  await page.goto('/verc/');
  await page.getByRole('button', { name: /圓環/ }).click();
  await page.waitForFunction(() => window.__game);
  await page.setViewportSize({ width: 844, height: 390 });
  await expect(page.getByText('把手機轉直再玩')).toBeVisible();
  await page.waitForTimeout(300);
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.getByRole('dialog', { name: '暫停' })).toBeVisible();
  await page.getByRole('button', { name: '繼續' }).click();
  await page.evaluate(() => { const t = setInterval(() => { const g = window.__game; if (g.S.phase !== 'play') clearInterval(t); else { const id = g.suggest(); if (id != null) g.sendById(id); } }, 60); });
  await page.getByRole('dialog', { name: '過關' }).getByRole('button', { name: '回首頁' }).click({ timeout: 90000 });
  await expect(page.getByRole('button', { name: '出車' })).toBeVisible();

  // A stored quick loss stays ahead of a longer loss with the same levels cleared.
  await page.evaluate(() => localStorage.setItem('verc.backend.v2', JSON.stringify({ coins: 0, runs: {}, scores: [
    { isVictory: false, gameSeconds: 1, cleared: 0, clearedAt: 0, settledAt: '2026-01-01T00:00:00Z' }] })));
  await page.getByRole('button', { name: '出車' }).click();
  await page.waitForFunction(() => window.__game?.S.t > 4);
  await page.evaluate(() => { window.__game.S.slots.forEach((_, i, a) => { a[i] = { state: 'parked', color: 'none', reserved: 0, cap: 1 }; }); });
  await page.getByRole('button', { name: '結束這局' }).click({ timeout: 30000 });
  await page.getByRole('button', { name: '排行榜' }).click();
  await expect(page.locator('.rank li').first()).toContainText('0:01');
});

// Phone browsers with their toolbars showing are much shorter than 2:1; the canvas must still reach every edge.
for (const [width, height] of [[390, 664], [360, 560], [390, 844], [430, 932], [320, 568]]) {
  test(`full bleed at ${width}x${height}`, async ({ page }) => {
    await page.setViewportSize({ width, height });
    await page.addInitScript(() => localStorage.setItem('verc.best.v2', JSON.stringify({ 0: 1, 1: 1, 2: 1, 3: 1, 4: 1 })));
    await page.goto('/verc/');
    await page.getByRole('button', { name: /尖峰/ }).click();
    await page.waitForFunction(() => window.__view && window.__game?.S.t > 1);
    const box = await page.locator('canvas').boundingBox();
    expect(box).toEqual({ x: 0, y: 0, width, height });
    const v = await page.evaluate(() => window.__view);
    expect(v.x0).toBeLessThanOrEqual(0.01);
    expect(v.y0).toBeLessThanOrEqual(32.01);
    expect(v.y0 + v.h).toBeGreaterThanOrEqual(1155.9);
    // A tap must land on the car that is drawn there.
    const id = await page.evaluate(() => { const g = window.__game; return g.S.cars.filter(g.canLeave).sort((a, b) => b.y - a.y)[0].id; });
    await tapCar(page, id);
    await expect.poll(() => page.evaluate((c) => window.__game.S.cars.some((k) => k.id === c), id)).toBe(false);
    await page.waitForTimeout(1200);
    await shot(page, `bleed-${width}x${height}`);
  });
}
