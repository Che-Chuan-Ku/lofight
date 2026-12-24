import { readFileSync } from 'node:fs';
import { expect, test } from '@playwright/test';

const shot = (page, name) => page.screenshot({ path: `test-results/shots/stack-${name}.png` });

// Clears level 1 following the belt, then fills the slots with the least wanted cars until level 2 jams.
async function clearOneThenJam(page) {
  await page.waitForFunction(() => window.__game?.S.phase === 'play');
  await page.evaluate(() => { const t = setInterval(() => { const g = window.__game; if (g.S.phase !== 'play') clearInterval(t); else { const id = g.suggest(); if (id != null) g.sendById(id); } }, 60); });
  await page.getByRole('button', { name: '下一關' }).click({ timeout: 90000 });
  await page.waitForFunction(() => window.__game?.S.level.index === 1 && window.__game.S.phase === 'play');
  await page.evaluate(() => { const t = setInterval(() => {
    const g = window.__game;
    if (g.S.phase !== 'play') { clearInterval(t); return; }
    if (!g.S.slots.includes(null)) return;
    const need = {};
    g.S.rows.forEach((r) => { if (r) need[r.color] = (need[r.color] || 0) + 1; });
    const c = g.S.cars.filter(g.canLeave).sort((a, b) => (need[a.color] || 0) - (need[b.color] || 0))[0];
    if (c) g.sendById(c.id);
  }, 60); });
  await page.getByRole('button', { name: '結束這局' }).click({ timeout: 90000 });
}

// The shipped page has no debug hook: swap in a debug build of the same source, on the same origin.
const useDebugBuild = (page) => page.route((u) => u.pathname === '/verc/', (r) => r.fulfill({ contentType: 'text/html', body: readFileSync('dist-stack/index.html', 'utf8') }));

async function signUp(page) {
  await page.locator('label[for="m-reg"]').click();
  await page.locator('#f-email').fill(`verc-${Date.now()}-${Math.floor(Math.random() * 1e6)}@example.com`);
  await page.locator('#f-pw-new').fill('stack-test-pass');
  await page.locator('label[for="f-consent"]').click({ position: { x: 5, y: 5 } });
  await page.locator('#f-submit').click();
}

test('picker -> game -> sign-up -> settled run -> leaderboard, separate from ver.S', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('link', { name: '開始玩 DAYWAR ver.C' }).scrollIntoViewIfNeeded();
  await expect.poll(() => page.locator('.sc-game-card--verc img').evaluate((i) => i.naturalWidth)).toBe(780);
  await shot(page, 'picker');
  await page.getByRole('link', { name: '開始玩 DAYWAR ver.C' }).click();
  await expect(page).toHaveURL(/\/verc\/$/);
  expect(await page.evaluate(() => window.__game)).toBeUndefined();
  await expect(page.getByText('沒登入也能玩')).toBeVisible();
  await shot(page, 'home-signed-out');

  await useDebugBuild(page);
  await page.getByRole('link', { name: '登入' }).click();
  await signUp(page);
  await expect(page).toHaveURL(/\/verc\/$/);
  await expect(page.getByRole('button', { name: '登出' })).toBeVisible();
  await shot(page, 'home-signed-in');

  const token = page.waitForRequest((r) => r.url().endsWith('/api/csg/v1/runs')).then((r) => r.headers().authorization);
  await page.getByRole('button', { name: '出車' }).click();
  const Authorization = await token;
  await page.route('**/actions/settle', (r) => r.abort(), { times: 1 });
  await clearOneThenJam(page);
  await expect(page.getByText('這局沒有保存')).toBeVisible();
  await page.getByRole('button', { name: '再存一次' }).click();
  await expect(page.getByText('獲得 5 金幣，共 5 金幣')).toBeVisible();
  await shot(page, 'result');
  await page.getByRole('button', { name: '排行榜' }).click();
  await expect(page.locator('.rank li').first()).toContainText('停在第 2 關');
  await shot(page, 'board');

  const get = async (path) => (await (await page.request.get('/api/csg/v1' + path, { headers: { Authorization } })).json()).data;
  expect((await get('/players/me/wallet?game=VERC')).coins).toBe(5);
  expect((await get('/players/me/wallet')).coins).toBe(0);
  expect((await get('/leaderboards?tier=BRONZE')).myRank).toBeNull();

  await page.getByRole('button', { name: '回首頁' }).click();
  await page.getByRole('button', { name: '登出' }).click();
  await expect(page.getByRole('link', { name: '登入' })).toBeVisible();
});

test('signed out: playable, nothing sent, result says so', async ({ page }) => {
  await useDebugBuild(page);
  const runs = [];
  page.on('request', (r) => { if (r.url().includes('/runs')) runs.push(r.url()); });
  await page.goto('/verc/');
  await page.getByRole('button', { name: '出車' }).click();
  await clearOneThenJam(page);
  await expect(page.getByText('沒登入，這局沒有保存')).toBeVisible();
  await expect(page.getByRole('link', { name: '登入' })).toBeVisible();
  expect(runs).toEqual([]);
});

test('other games and platform pages still answer; /verc redirects', async ({ request }) => {
  for (const p of ['/', '/vers/', '/verc/', '/login.html', '/api/csg/v1/leaderboards?tier=BRONZE']) expect((await request.get(p)).status(), p).toBe(200);
  const r = await request.get('/verc', { maxRedirects: 0 });
  expect([r.status(), r.headers().location]).toEqual([301, '/verc/']);
  expect((await request.get('/verc/nope.js')).status()).toBe(404);
});

test('run cannot be opened: the player is told during play', async ({ page }) => {
  await page.goto('/login.html?next=/verc/');
  await signUp(page);
  await expect(page.getByRole('button', { name: '登出' })).toBeVisible();
  await page.route('**/api/csg/v1/runs', (r) => r.abort());
  await page.getByRole('button', { name: '出車' }).click();
  await expect(page.getByText('連線失敗，這局不會保存')).toBeVisible();
  await shot(page, 'unsaved');
});
