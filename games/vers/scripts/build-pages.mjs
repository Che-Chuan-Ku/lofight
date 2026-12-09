// D41: crawlable static pages next to the single-file game build.
// Runs after `vite build` and writes into dist/:
//   intro.html, guide.html, bosses.html, faq.html, updates.html, about.html (redirect to intro)
//   The game lives under /vers/ (BASE); the platform service owns / (games, privacy, terms, contact, ads.txt, root robots/sitemap).
//   assets/tiles.png, ground.png, wall.png, logo-sprite.png, game-thumb-daywar.png
//   sitemap.xml (served as /vers/sitemap.xml; no robots.txt: the platform's root robots.txt points at it)
// Copy comes from src/content/*.js. Chrome is the shared single source in shared/site-chrome/ (chrome.css,
// theme-daywar.css, drawer.js), the same files the game page and the platform use. No ad script.
import { readFileSync, writeFileSync, mkdirSync, copyFileSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { BOSS_TILES, BOSS9_TILE } from '../src/game/constants.js';
import { TILE_B64 } from '../src/game/tiles.js';
import { writeTileAssets } from './png-tiles.mjs';

const root = new URL('../', import.meta.url);
const dist = fileURLToPath(new URL('dist/', root));
const pkg = JSON.parse(readFileSync(new URL('package.json', root), 'utf8'));
// src/config.js reads the Vite define __APP_VERSION__; provide it before importing the content modules.
globalThis.__APP_VERSION__ = pkg.version;

const { GUIDE } = await import('../src/content/guide.js');
const { BOSSES } = await import('../src/content/bosses.js');
const { FAQ } = await import('../src/content/faq.js');
const { ABOUT } = await import('../src/content/about.js');
const { CHANGELOG } = await import('../src/content/changelog.js');
const { HOME } = await import('../src/content/home.js');

const SITE_URL = (process.env.SITE_URL || 'https://daywar.net').replace(/\/+$/, '');
const SITE = 'DAYWAR ver.S';   // game name
const PLATFORM = 'DAYWAR';    // maker / whole-site name (footer)
const BASE = '/vers/';         // sub-path the game is served from
// index.html's font request plus Noto Sans TC 400 for body text (index.html keeps its own request untouched: the game
// UI is tuned to the weights it loads).
const FONTS = 'https://fonts.googleapis.com/css2?family=Luckiest+Guy&family=Noto+Sans+TC:wght@400;500;700;900&display=swap';
const TOKENS = readFileSync(new URL('../src/styles/tokens.css', import.meta.url), 'utf8');
const SHARED = new URL('../../../shared/site-chrome/', import.meta.url);
const CHROME_CSS = readFileSync(new URL('chrome.css', SHARED), 'utf8') + '\n' + readFileSync(new URL('theme-daywar.css', SHARED), 'utf8');
const DRAWER_SRC = readFileSync(new URL('drawer.js', SHARED), 'utf8');

// href is the real link; file only marks aria-current for pages this build writes under /vers/.
// Header nav (4 links, fits the tablet header); rail, drawer and footer add the developer log.
const PRIMARY = [
  { file: 'intro.html', href: BASE + 'intro.html', label: '遊戲介紹' },
  { file: 'guide.html', href: BASE + 'guide.html', label: '遊戲指南' },
  { file: 'bosses.html', href: BASE + 'bosses.html', label: '魔王攻略' },
  { file: 'faq.html', href: BASE + 'faq.html', label: '常見問題' }
];
const GAME_LINKS = [...PRIMARY, { file: 'updates.html', href: BASE + 'updates.html', label: '開發者日誌' }];
// Footer row 2: platform pages at the root, then the way back to all games.
const SITE_LINKS = [
  { file: null, href: '/privacy.html', label: '隱私權政策' },
  { file: null, href: '/terms.html', label: '服務條款' },
  { file: null, href: '/contact.html', label: '聯絡我們' },
  { file: null, href: '/', label: '所有遊戲' }
];
const ALL_GAMES = '所有遊戲';
// Only pages under /vers/. Root pages are in the platform sitemap.
const SITEMAP = ['', 'intro.html', 'guide.html', 'bosses.html', 'faq.html', 'updates.html'];

const esc = s => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

function inline(v) {
  return (Array.isArray(v) ? v : [v]).map(s => {
    if (typeof s === 'string') return esc(s);
    const ext = /^https?:/.test(s.href);
    return '<a href="' + esc(s.href) + '"' + (ext ? ' target="_blank" rel="noopener noreferrer"' : '') + '>' + esc(s.text) + '</a>';
  }).join('');
}
function block(b) {
  if (b && b.ul) return '<ul>' + b.ul.map(li => '<li>' + inline(li) + '</li>').join('') + '</ul>';
  if (b && b.h3) return '<h3>' + esc(b.h3) + '</h3>\n' + (b.blocks || []).map(block).join('\n');
  return '<p>' + inline(b) + '</p>';
}
function plainInline(v) {
  return (Array.isArray(v) ? v : [v]).map(s => typeof s === 'string' ? s : s.text).join('');
}
function plainBlock(b) {
  if (b && b.ul) return b.ul.map(plainInline).join('\n');
  if (b && b.h3) return [b.h3, ...(b.blocks || []).map(plainBlock)].filter(Boolean).join('\n');
  return plainInline(b);
}
function stringsOf(v, out = []) {
  if (typeof v === 'string') out.push(v);
  else if (Array.isArray(v)) v.forEach(x => stringsOf(x, out));
  else if (v && typeof v === 'object') {
    if (v.text) out.push(v.text);
    else Object.values(v).forEach(x => stringsOf(x, out));
  }
  return out;
}

// CSS sprite on the 12-column Kenney sheet. Decorative marks omit a name; boss art gets one.
function spr(tile, { tint = '', label = '', small = false } = {}) {
  const c = tile % 12, r = (tile / 12) | 0;
  const cls = 'spr' + (small ? ' sm' : '') + (tint ? ' tint-' + tint : '');
  const style = '--c:' + c + ';--r:' + r;
  if (!label) return '<span class="' + cls + '" style="' + style + '" aria-hidden="true"></span>';
  return '<span class="' + cls + '" style="' + style + '" role="img" aria-label="' + esc(label) + '"></span>';
}

function bossLook(tier, n) {
  if (tier === 'NORMAL' && n === 9) return { tile: BOSS9_TILE, tint: 'dark' };
  if (tier === 'EXTRA' && n === 7) return { tile: BOSS9_TILE, tint: 'purple' };
  return { tile: BOSS_TILES[n - 1], tint: '' };
}
function bossId(tier, n) { return tier.toLowerCase() + '-' + n; }
function bossLabel(tier, n) { return tier + ' 第 ' + n + ' 王'; }

function heading(tag, text) {
  return '<' + tag + '>' + esc(text) + '</' + tag + '>';
}
function panel(title, inner, id, tag = 'h2', el = 'section') {
  const idAttr = id ? ' id="' + esc(id) + '"' : '';
  return '<' + el + ' class="sc-section"' + idAttr + '>\n' + heading(tag, title) + '\n' + inner + '\n</' + el + '>';
}
function subnav(items) {
  return '<nav class="sc-chips" aria-label="本頁目錄">' + items.map(s => '<a href="#' + esc(s.id) + '">' + esc(s.h) + '</a>').join('') + '</nav>';
}
function withIds(list) {
  return list.map((s, i) => ({ ...s, id: s.id || ('sec-' + i) }));
}
function sections(list) {
  const items = withIds(list);
  return subnav(items) + '\n' + items.map(s => panel(s.h, (s.blocks || []).map(block).join('\n'), s.id)).join('\n');
}
function termsBody(list) {
  return sections(list);
}

function bossHeading(tier, text) {
  const m = /^第 (\d+) 王$/.exec(text);
  const badge = '<span class="badge ' + (tier === 'EXTRA' ? 'extra' : 'normal') + '">' + tier + '</span>';
  const title = m ? '第 <span class="num">' + m[1] + '</span> 王' : esc(text);
  return '<h3>' + badge + title + '</h3>';
}
function bossBody(list) {
  const index = { NORMAL: [], EXTRA: [] };
  const body = list.map(s => {
    const tier = s.h === 'NORMAL' || s.h === 'EXTRA' ? s.h : null;
    const parts = [];
    for (const b of s.blocks) {
      if (b && b.h3 && tier) {
        const n = Number((/^第 (\d+) 王$/.exec(b.h3) || [])[1]);
        const look = bossLook(tier, n);
        const id = bossId(tier, n);
        const label = bossLabel(tier, n);
        index[tier].push({ id, n, look, label });
        parts.push('<article class="card" id="' + id + '">\n' + spr(look.tile, { tint: look.tint, label }) + '\n<div>\n' + bossHeading(tier, b.h3) + '\n' + (b.blocks || []).map(block).join('\n') + '\n</div>\n</article>');
      } else parts.push(block(b));
    }
    return panel(s.h, parts.join('\n'));
  }).join('\n');
  const row = (tier, items) => '<div><p class="idx-label">' + tier + '</p><div class="idx-row">' + items.map(it => '<a href="#' + it.id + '">' + spr(it.look.tile, { tint: it.look.tint, label: it.label }) + '</a>').join('') + '</div></div>';
  const nav = '<nav class="boss-index" aria-label="魔王索引">\n' + row('NORMAL', index.NORMAL) + '\n' + row('EXTRA', index.EXTRA) + '\n</nav>';
  return nav + '\n' + body;
}
// FAQ accordion: native <details>, answers stay in the HTML (crawlable); the first question starts open.
function faqBody(list) {
  const items = withIds(list);
  let first = true;
  const body = items.map(s => {
    const inner = s.qa
      ? '<div class="sc-faq">\n' + s.qa.map(item => {
        const open = first ? ' open' : '';
        first = false;
        return '<details' + open + '>\n<summary>' + esc(item.q) + '</summary>\n<div class="sc-faq__answer">\n' + item.a.map(block).join('\n') + '\n</div>\n</details>';
      }).join('\n') + '\n</div>'
      : (s.blocks || []).map(block).join('\n');
    return panel(s.h, inner, s.id);
  }).join('\n');
  return subnav(items) + '\n' + body;
}
function faqJsonLd(list) {
  const mainEntity = [];
  for (const s of list) {
    for (const item of s.qa || []) {
      mainEntity.push({
        '@type': 'Question',
        name: item.q,
        acceptedAnswer: { '@type': 'Answer', text: item.a.map(plainBlock).filter(Boolean).join('\n') }
      });
    }
  }
  return { '@context': 'https://schema.org', '@type': 'FAQPage', mainEntity };
}

// Content-page extras on top of the shared chrome: boss cards, sprites, tier badges.
const EXTRA = `
.spr { image-rendering: pixelated; }
.card { display: flex; gap: 12px; align-items: flex-start; margin: 12px 0 0; padding: 16px;
  background: var(--sc-surface-1); border: 1px solid var(--sc-line); border-radius: var(--sc-r-md); }
.sc-page .card h3 { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin: 0 0 8px; font-family: var(--sc-font-body); font-size: 18px; letter-spacing: 0; }
.card p:last-child, .card ul:last-child { margin-bottom: 0; }
.badge { font-weight: 700; font-size: 13px; letter-spacing: 1px; line-height: 1; padding: 4px 8px; border-radius: 6px; color: var(--color-text-on-tier); }
.badge.normal { background: var(--color-tier-normal); }
.badge.extra { background: var(--color-tier-extra); }
.spr { display: block; flex: none; width: 48px; height: 48px; background: url(/vers/assets/tiles.png) no-repeat;
  background-size: calc(12 * 48px) calc(11 * 48px);
  background-position: calc(var(--c) * -48px) calc(var(--r) * -48px); }
.spr.tint-dark { background-color: rgba(120, 0, 40, 0.55); background-blend-mode: multiply; }
.spr.tint-purple { background-color: rgba(150, 40, 255, 0.5); background-blend-mode: multiply; }
.boss-index { display: flex; flex-wrap: wrap; gap: 16px 28px; margin: 32px 0 0; max-width: 720px; }
.idx-label { margin: 0 0 6px; font-size: 14px; letter-spacing: 1px; color: var(--sc-text-2); font-weight: 700; }
.idx-row { display: flex; flex-wrap: wrap; gap: 6px; }
.idx-row a { display: flex; align-items: center; justify-content: center; width: 48px; height: 48px; }
`.trim();

const CSS = TOKENS + '\n' + CHROME_CSS + '\n' + EXTRA;

function linkList(items, file, cls = '') {
  const c = cls ? ' class="' + cls + '"' : '';
  return items.map(p => {
    const cur = p.file && p.file === file ? ' aria-current="page"' : '';
    return '<a' + c + ' href="' + p.href + '"' + cur + '>' + esc(p.label) + '</a>';
  }).join('');
}
const DRAWER_JS = '<script>\n' + DRAWER_SRC.trim() + '\n</script>';
const BRAND = '<a class="sc-brandmark" href="/" aria-label="DAYWAR ' + ALL_GAMES + '" title="' + ALL_GAMES + '">DAYWAR</a>';
const GAME_NAME = '<a class="sc-game-name" href="' + BASE + '">' + SITE + '</a>';
const START = label => '<a class="sc-btn sc-btn--primary" href="' + BASE + '">' + label + '</a>';

// Header (phones / tablets), drawer (phones) and rail (desktop, from 1024px). Content pages carry the red start button.
function chrome(file) {
  return `<a class="sc-skip" href="#main">跳到主要內容</a>
<header class="site-header sc-header">
  <div class="sc-header__inner">
    ${BRAND}
    ${GAME_NAME}
    <nav class="nav-primary sc-nav" aria-label="主要導覽">${linkList(PRIMARY, file)}</nav>
    <div class="sc-header-actions">${START('開始遊戲')}</div>
    <button class="menu-btn sc-menu-btn" type="button" aria-expanded="false" aria-controls="site-drawer" aria-label="開啟選單"><span class="sc-menu-icon"></span></button>
  </div>
</header>
<nav class="nav-drawer sc-drawer" id="site-drawer" aria-label="選單">
  ${START('開始遊戲')}
  ${linkList(GAME_LINKS, file, 'sc-drawer__link')}
  <div class="sc-drawer__spacer"></div>
  <a class="sc-drawer__back" href="/">${ALL_GAMES}</a>
</nav>
<aside class="sc-rail" aria-label="遊戲導覽">
  ${BRAND}
  ${GAME_NAME}
  ${START('開始遊戲')}
  <nav class="sc-rail__nav" aria-label="主要導覽">${linkList(GAME_LINKS, file)}</nav>
  <div class="sc-rail__spacer"></div>
  <a class="sc-rail__back" href="/">${ALL_GAMES}</a>
</aside>`;
}
function footer(file) {
  return `<footer class="site-footer sc-footer">
<div class="sc-footer__inner">
<nav class="sc-footer-row" aria-label="頁尾：遊戲">${linkList(GAME_LINKS, file)}</nav>
<nav class="sc-footer-row" aria-label="頁尾：站務">${linkList(SITE_LINKS, file)}</nav>
<p class="sc-footer-meta">© ${PLATFORM}</p>
</div>
</footer>`;
}

function page({ file, title, description, lead, body, jsonLd }) {
  return `<!doctype html>
<html lang="zh-Hant">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="color-scheme" content="dark">
<title>${esc(title)}｜${SITE}</title>
<meta name="description" content="${esc(description)}">
<link rel="canonical" href="${esc(SITE_URL + BASE + file)}">
<link rel="stylesheet" href="${FONTS}">
${jsonLd ? '<script type="application/ld+json">' + JSON.stringify(jsonLd).replace(/</g, '\\u003c') + '</script>' : ''}
<style>
${CSS}
</style>
</head>
<body class="sc-doc sc-has-rail">
${chrome(file)}
<main class="sc-page" id="main" tabindex="-1">
<h1>${esc(title)}</h1>
${lead ? '<p class="sc-lead">' + esc(lead) + '</p>' : ''}
${body}
</main>
${footer(file)}
${DRAWER_JS}
</body>
</html>
`;
}

function unlink(node, href) {
  if (typeof node === 'string' || node == null) return node;
  if (Array.isArray(node)) return node.map(x => unlink(x, href));
  if (typeof node === 'object') {
    if (node.href === href && node.text) return node.text;
    const out = {};
    for (const [k, v] of Object.entries(node)) out[k] = unlink(v, href);
    return out;
  }
  return node;
}
const guideSections = GUIDE.sections
  .filter(s => s.h !== '還想看細的')
  .map(s => unlink(s, '/privacy.html'));

function introBody() {
  const paras = HOME.paragraphs.slice(0, 4).map(p => '<p>' + esc(p) + '</p>').join('\n');
  const about = ABOUT.sections.map((s, i) => ({ ...s, id: ['what-about', 'credits', 'contact'][i] || ('about-' + i) }));
  const chips = [{ id: 'what-game', h: '這款遊戲在做什麼' }, ...about.map(s => ({ id: s.id, h: s.h }))];
  const home = panel('這款遊戲在做什麼', paras, 'what-game');
  const rest = about.map(s => panel(s.h, s.blocks.map(block).join('\n'), s.id)).join('\n');
  return subnav(chips) + '\n' + home + '\n' + rest;
}

function updatesBody() {
  const items = CHANGELOG.map(v => ({
    id: 'v' + v.version.replace(/\./g, '-'),
    h: 'v' + v.version,
    date: v.date,
    items: v.items
  }));
  return subnav(items) + '\n' + items.map(v => panel(v.h, '<p class="sc-meta"><time datetime="' + esc(v.date) + '">' + esc(v.date) + '</time></p>\n<ul>' + v.items.map(t => '<li>' + esc(t) + '</li>').join('') + '</ul>', v.id)).join('\n');
}

const aboutRedirect = `<!doctype html>
<html lang="zh-Hant">
<head>
<meta charset="utf-8">
<meta http-equiv="refresh" content="0; url=${BASE}intro.html">
<link rel="canonical" href="${SITE_URL}${BASE}intro.html">
<title>遊戲介紹｜${SITE}</title>
<script>location.replace('${BASE}intro.html');</script>
</head>
<body>
<p><a href="${BASE}intro.html">遊戲介紹</a></p>
</body>
</html>
`;

const out = {
  'intro.html': page({
    file: 'intro.html', title: '遊戲介紹',
    description: 'DAYWAR ver.S 是一款打開瀏覽器就能玩的塔防遊戲。個人開發，素材來源與聯絡方式。',
    lead: ABOUT.lead, body: introBody()
  }),
  'guide.html': page({ file: 'guide.html', title: GUIDE.title, description: GUIDE.description, lead: GUIDE.lead, body: sections(guideSections) }),
  'bosses.html': page({ file: 'bosses.html', title: BOSSES.title, description: BOSSES.description, lead: BOSSES.lead, body: bossBody(BOSSES.sections) }),
  'faq.html': page({ file: 'faq.html', title: FAQ.title, description: FAQ.description, lead: FAQ.lead, body: faqBody(FAQ.sections), jsonLd: faqJsonLd(FAQ.sections) }),
  'updates.html': page({
    file: 'updates.html', title: '開發者日誌',
    description: 'DAYWAR ver.S 開發者日誌：每個版本改了什麼，以玩家看得懂的話寫成。',
    lead: '每一版改了什麼。說得很少，但都是真的。',
    body: updatesBody()
  }),
  'about.html': aboutRedirect,
  'sitemap.xml': '<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
    + SITEMAP.map(f => '  <url><loc>' + esc(SITE_URL + BASE + f) + '</loc></url>').join('\n')
    + '\n</urlset>\n'
};

mkdirSync(dist, { recursive: true });
for (const [name, text] of Object.entries(out)) writeFileSync(dist + name, text);
writeTileAssets(dist + '/assets', Buffer.from(TILE_B64, 'base64'));
copyFileSync(fileURLToPath(new URL('../public/assets/logo-sprite.png', import.meta.url)), dist + '/assets/logo-sprite.png');
copyFileSync(fileURLToPath(new URL('../public/assets/game-thumb-daywar.png', import.meta.url)), dist + '/assets/game-thumb-daywar.png');

const htmlFiles = ['intro.html', 'guide.html', 'bosses.html', 'faq.html', 'about.html', 'updates.html'];
const built = Object.fromEntries(htmlFiles.map(name => [name, readFileSync(dist + name, 'utf8')]));
function expectIn(file, texts) {
  for (const t of texts) if (t && !built[file].includes(t)) throw new Error(file + ' is missing copy: ' + t.slice(0, 40));
}
expectIn('guide.html', stringsOf(guideSections));
expectIn('intro.html', HOME.paragraphs.slice(0, 4));
expectIn('intro.html', [ABOUT.lead, ...stringsOf(ABOUT.sections)]);
expectIn('bosses.html', stringsOf(BOSSES.sections).filter(t => !/^第 \d+ 王$/.test(t)));
expectIn('faq.html', FAQ.sections.flatMap(s => s.qa ? s.qa.flatMap(q => [q.q, ...stringsOf(q.a)]) : stringsOf(s.blocks || [])));
if (built['intro.html'].includes(HOME.paragraphs[4])) throw new Error('intro.html must not include the removed nav paragraph');
if (built['guide.html'].includes('還想看細的')) throw new Error('guide.html must omit the nav-only section');
// The guide body's own privacy link is unlinked; the chrome links it once (footer row 2; the drawer has no legal links).
if ((built['guide.html'].match(/href="\/privacy\.html"/g) || []).length !== 1) throw new Error('privacy link should be the footer link only');
if (!built['guide.html'].includes('我們會保存哪些資料，請看 隱私權政策')) throw new Error('guide account sentence lost its privacy words');
if ((built['bosses.html'].match(/<article class="card"/g) || []).length !== 16) throw new Error('bosses.html should have 16 boss cards');
// FAQ accordion: one <details> per question, the question in <summary>, the answer inside it (still in the HTML).
const qaItems = FAQ.sections.flatMap(s => s.qa || []);
if ((built['faq.html'].match(/<details[\s>]/g) || []).length !== qaItems.length) throw new Error('faq.html should have one <details> per question');
for (const q of qaItems) if (!built['faq.html'].includes('<summary>' + esc(q.q) + '</summary>')) throw new Error('faq.html question not in a <summary>: ' + q.q.slice(0, 40));
if ((built['faq.html'].match(/<\/details>/g) || []).length !== qaItems.length) throw new Error('faq.html <details> not closed');
if ((built['faq.html'].match(/<script/g) || []).length !== 2) throw new Error('faq.html should have the FAQPage script and the drawer script');
if (!built['faq.html'].includes('application/ld+json')) throw new Error('faq.html missing FAQPage json-ld');
if (!built['about.html'].includes('url=/vers/intro.html')) throw new Error('about.html must redirect to /vers/intro.html');
// Platform-owned pages must not be written here any more (the platform serves them at the root).
for (const f of ['games.html', 'privacy.html', 'terms.html', 'contact.html', 'robots.txt', 'ads.txt']) {
  if (existsSync(dist + f)) throw new Error(f + ' belongs to the platform and must not be built into dist/');
}
const sitemap = readFileSync(dist + 'sitemap.xml', 'utf8');
for (const f of SITEMAP) if (!sitemap.includes('<loc>' + SITE_URL + BASE + f + '</loc>')) throw new Error('sitemap missing ' + BASE + f);
for (const loc of sitemap.match(/<loc>[^<]+<\/loc>/g)) if (!loc.startsWith('<loc>' + SITE_URL + BASE)) throw new Error('sitemap must only list /vers/ pages: ' + loc);
if (sitemap.includes('/about.html')) throw new Error('sitemap should not list the about redirect');
// Every site-internal link/asset in the static pages is either under /vers/ or one of the platform root pages.
const ROOT_OK = new Set(['/', '/privacy.html', '/terms.html', '/contact.html']);
for (const [name, html] of Object.entries(built)) {
  for (const m of html.matchAll(/(?:href|src)="(\/[^"]*)"/g)) {
    const u = m[1].split('#')[0];
    if (!u.startsWith(BASE) && !ROOT_OK.has(u)) throw new Error(name + ' has an unprefixed internal link: ' + m[1]);
  }
  if (/url\(\/assets\//.test(html)) throw new Error(name + ' has an unprefixed css url(/assets/...)');
}
const staticHtml = Object.values(built).join('\n');
if (/adsbygoogle|pagead|adBreak/.test(staticHtml)) throw new Error('static pages must not load ads');
if (Object.entries(built).some(([n, h]) => n !== 'faq.html' && /<details/.test(h))) throw new Error('only faq.html may collapse copy (answers)');
// Chrome on every content page: wordmark -> platform, game name -> game, red start button -> game, "所有遊戲" -> /.
for (const name of ['intro.html', 'guide.html', 'bosses.html', 'faq.html', 'updates.html']) {
  const html = built[name];
  const need = [BRAND, GAME_NAME, START('開始遊戲'), '<a class="sc-drawer__back" href="/">' + ALL_GAMES + '</a>', '<a class="sc-rail__back" href="/">' + ALL_GAMES + '</a>', '<a href="/">' + ALL_GAMES + '</a>'];
  for (const t of need) if (!html.includes(t)) throw new Error(name + ' chrome is missing ' + t.slice(0, 60));
  if ((html.match(/<h1[\s>]/g) || []).length !== 1) throw new Error(name + ' should have exactly one <h1>');
  if (/<h4[\s>]/.test(html)) throw new Error(name + ' heading levels go deeper than h3');
}
if (/ground\.png|wall\.png/.test(staticHtml)) throw new Error('static pages must not use the brick texture');

// Home intro under the game (user 2026-11-08): crawlable copy before the footer. On phones the stage fills the
// first screen, so it only shows after scrolling down. Ad review reads this; the game itself is a canvas.
function homeIntro() {
  const p = HOME.paragraphs;
  const latest = CHANGELOG[0];
  const sections = [
    ['這是什麼遊戲', p.slice(0, 2)],
    ['NORMAL 與 EXTRA', [p[2]]],
    ['金幣、商店與存檔', [p[3]]]
  ].map(([h, ps]) => panel(h, ps.map(t => '<p>' + esc(t) + '</p>').join('\n'), null, 'h3', 'div'));
  const more = '<div class="sc-section"><p>魔王怎麼出招看<a href="' + BASE + 'bosses.html">魔王攻略</a>，操作與道具看<a href="' + BASE + 'guide.html">遊戲指南</a>，存檔與登入看<a href="' + BASE + 'faq.html">常見問題</a>。</p></div>';
  const news = panel('最新更新', '<p class="sc-meta">v' + esc(latest.version) + '・' + esc(latest.date) + '</p>\n<ul>'
    + latest.items.map(t => '<li>' + esc(t) + '</li>').join('') + '</ul>\n<p><a href="' + BASE + 'updates.html">看全部開發者日誌</a></p>', null, 'h3', 'div');
  // The game screen carries the page's only <h1>; the intro starts at h2 and its parts are h3.
  return '<section class="home-intro sc-page" aria-labelledby="home-intro-h">\n<h2 id="home-intro-h" class="home-intro__title">遊戲介紹</h2>\n'
    + sections.join('\n') + '\n' + more + '\n' + news + '\n</section>';
}
const INTRO_MARK = /<!-- HOME_INTRO:[^>]*-->/;
let indexHtml = readFileSync(dist + 'index.html', 'utf8');
if (!INTRO_MARK.test(indexHtml)) throw new Error('dist/index.html missing the HOME_INTRO marker');
indexHtml = indexHtml.replace(INTRO_MARK, () => homeIntro());
writeFileSync(dist + 'index.html', indexHtml);
if (indexHtml.includes(HOME.paragraphs[4])) throw new Error('home must not render the removed nav paragraph');
for (const href of [BASE + 'intro.html', BASE + 'guide.html', BASE + 'bosses.html', BASE + 'faq.html', BASE + 'updates.html', '/', '/contact.html', '/terms.html', '/privacy.html']) {
  if (!indexHtml.includes('href="' + href + '"')) throw new Error('dist/index.html missing ' + href);
}
for (const m of indexHtml.matchAll(/(?:href|src)="(\/[^"]*)"/g)) {
  const u = m[1].split('#')[0];
  if (!u.startsWith(BASE) && !ROOT_OK.has(u)) throw new Error('dist/index.html has an unprefixed internal link: ' + m[1]);
}
if (/games\.html/.test(indexHtml)) throw new Error('dist/index.html must not link games.html (platform home is /)');
const fontLinks = indexHtml.match(/fonts\.googleapis\.com/g) || [];
if (fontLinks.length !== 1) throw new Error('index.html should load Google Fonts once, found ' + fontLinks.length);
// Game page chrome: wordmark and every "所有遊戲" entry go to the platform, the game name to the game; no login or
// start button in the header / rail (the game has its own); no heading in the chrome (the game owns the <h1>).
for (const t of ['class="sc-brandmark" href="/"', 'class="sc-game-name" href="/vers/"', '<a class="sc-drawer__back" href="/">所有遊戲</a>',
  '<a class="sc-rail__back" href="/">所有遊戲</a>', '<a href="/">所有遊戲</a>', 'class="sc-exit sc-stage-exit" href="/" aria-label="所有遊戲"',
  'class="sc-exit sc-game-exit" href="/" aria-label="所有遊戲"', 'id="site-header"', 'class="stage-region"', 'id="game-frame"']) {
  if (!indexHtml.includes(t)) throw new Error('dist/index.html chrome is missing ' + t);
}
const chromeOnly = indexHtml.slice(indexHtml.indexOf('<body'), indexHtml.indexOf('<main'));
if (/sc-btn|登入/.test(chromeOnly)) throw new Error('dist/index.html header / drawer / rail must not carry start or login buttons');
if (/<h1[\s>]/.test(indexHtml.replace(/<script[\s\S]*?<\/script>/g, ''))) throw new Error('dist/index.html chrome must not add an <h1> (the game has one)');

console.log('build-pages: wrote ' + Object.keys(out).join(', ') + ', assets (SITE_URL=' + SITE_URL + ')');
