// Platform static site: game picker (index.html) + privacy / terms / contact + robots.txt / sitemap.xml.
// Zero dependencies. Writes ../dist/ (platform/dist locally, /build/dist in the Docker build).
// Chrome (header, footer, page and card styles, theme) is the shared single source in shared/site-chrome/, the same
// files games/vers uses; the Docker build copies that folder next to platform/ (platform/Dockerfile).
import { readFileSync, writeFileSync, mkdirSync, copyFileSync, rmSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const dist = fileURLToPath(new URL('../dist/', import.meta.url));
const here = p => new URL(p, import.meta.url);

const { PRIVACY } = await import('./content/privacy.js');
const { TERMS } = await import('./content/terms.js');
const { CONTACT } = await import('./content/contact.js');

const SITE_URL = (process.env.SITE_URL || 'https://daywar.net').replace(/\/+$/, '');
const SITE = 'DAYWAR';
const ASSETS = '/assets/platform/';
// Noto Sans TC for text; Luckiest Guy only for the DAYWAR ver.S card title (same request as the game pages).
const FONTS = 'https://fonts.googleapis.com/css2?family=Luckiest+Guy&family=Noto+Sans+TC:wght@400;500;700;900&display=swap';
const SHARED = here('../../shared/site-chrome/');
const CSS = readFileSync(new URL('chrome.css', SHARED), 'utf8') + '\n' + readFileSync(new URL('theme-platform.css', SHARED), 'utf8');

// Platform-level navigation only (no login yet: the header's right side stays empty); each game keeps its own
// navigation under its own path.
const FOOTER = [
  { file: 'privacy.html', label: '隱私權政策' },
  { file: 'terms.html', label: '服務條款' },
  { file: 'contact.html', label: '聯絡我們' }
];
const SITEMAP = ['', 'privacy.html', 'terms.html', 'contact.html'];

// Card shape: { id, name, description, media, href }. Each card's colours live in theme-platform.css
// (.sc-game-card--<id>); media is an <img> or CSS art. Unreleased games are not listed: one strip says more are coming.
const GAMES = [
  {
    id: 'daywar',
    name: 'DAYWAR ver.S',
    description: 'DAYWAR ver.S 是一款打開瀏覽器就能玩的塔防遊戲。',
    media: '<img src="' + ASSETS + 'game-card-daywar.png" width="390" height="219" alt="DAYWAR ver.S 遊戲畫面">',
    href: '/vers/'
  },
  {
    // Separate app (its own containers and accounts), served under /gomoku/ by the edge gateway.
    id: 'gomoku',
    name: '五子棋 Gomoku',
    description: '15×15 棋盤的五子棋，可以同機雙人、線上連線，也能單人闖關。',
    media: '<div class="sc-art-board" role="img" aria-label="五子棋棋盤示意"><div class="sc-art-board__grid">'
      + [['b', 50, 50], ['w', 75, 50], ['b', 75, 75], ['w', 50, 25]].map(([c, x, y]) => '<span class="sc-art-stone sc-art-stone--' + c + '" style="left:' + x + '%;top:' + y + '%"></span>').join('')
      + '</div></div>',
    href: '/gomoku'
  }
];
const SOON = '更多遊戲製作中';

const esc = s => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const href = f => '/' + f;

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
function panel(title, inner, id) {
  const idAttr = id ? ' id="' + esc(id) + '"' : '';
  return '<section class="sc-section"' + idAttr + '>\n<h2>' + esc(title) + '</h2>\n' + inner + '\n</section>';
}
function subnav(items) {
  return '<nav class="sc-chips" aria-label="本頁目錄">' + items.map(s => '<a href="#' + esc(s.id) + '">' + esc(s.h) + '</a>').join('') + '</nav>';
}
function sections(list) {
  const items = list.map((s, i) => ({ ...s, id: s.id || ('sec-' + i) }));
  return subnav(items) + '\n' + items.map(s => panel(s.h, (s.blocks || []).map(block).join('\n'), s.id)).join('\n');
}

function footerNav(file) {
  return '<nav class="sc-footer-row" aria-label="頁尾">' + FOOTER.map(p => {
    const cur = p.file === file ? ' aria-current="page"' : '';
    return '<a href="' + href(p.file) + '"' + cur + '>' + esc(p.label) + '</a>';
  }).join('') + '</nav>';
}
// Old links such as /#stage pointed at the game home; send them to the game now living under /vers/.
const STAGE_JS = `<script>if (location.hash === '#stage') location.replace('/vers/#stage');</script>`;

// Header: the wordmark only (login comes with the platform accounts, later). No drawer: nothing to put in it.
function chrome(file) {
  const cur = file === '' ? ' aria-current="page"' : '';
  return `<a class="sc-skip" href="#main">跳到主要內容</a>
<header class="sc-header">
  <div class="sc-header__inner">
    <a class="sc-brandmark" href="/"${cur} aria-label="DAYWAR 所有遊戲" title="所有遊戲">${SITE}</a>
  </div>
</header>`;
}

function page({ file, title, fullTitle, description, lead, body, head = '' }) {
  return `<!doctype html>
<html lang="zh-Hant">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="color-scheme" content="dark">
<title>${esc(fullTitle || title + '｜' + SITE)}</title>
<meta name="description" content="${esc(description)}">
<link rel="canonical" href="${esc(SITE_URL + '/' + file)}">
<link rel="icon" href="${ASSETS}logo-sprite.png" type="image/png">
<link rel="stylesheet" href="${FONTS}">
<style>
${CSS}
</style>
${head}
</head>
<body class="sc-doc">
${chrome(file)}
<main class="sc-page" id="main" tabindex="-1">
<section>
<h1>${esc(title)}</h1>
${lead ? '<p class="sc-lead">' + esc(lead) + '</p>' : ''}
</section>
${body}
</main>
<footer class="sc-footer">
<div class="sc-footer__inner">
${footerNav(file)}
<p class="sc-footer-meta">© ${SITE}</p>
</div>
</footer>
</body>
</html>
`;
}

function gamesBody() {
  const cards = GAMES.map(g => '<li>\n<article class="sc-game-card sc-game-card--' + g.id + '">\n<div class="sc-game-card__media">' + g.media + '</div>\n'
    + '<div class="sc-game-card__body">\n<h2>' + esc(g.name) + '</h2>\n<p>' + esc(g.description) + '</p>\n'
    + '<a class="sc-btn sc-btn--card" href="' + esc(g.href) + '" aria-label="開始玩 ' + esc(g.name) + '">開始玩</a>\n</div>\n</article>\n</li>').join('\n');
  return '<section aria-label="遊戲清單">\n<ul class="sc-card-grid sc-platform-grid">\n' + cards + '\n<li class="sc-soon-strip">' + SOON + '</li>\n</ul>\n</section>';
}

const updated = d => '\n<p class="sc-meta sc-section">最後更新：<time datetime="' + esc(d) + '">' + esc(d) + '</time></p>';

const out = {
  'index.html': page({
    file: '', title: '遊戲', fullTitle: 'DAYWAR｜網頁小遊戲',
    description: 'DAYWAR 是個人創作的網頁遊戲站，打開瀏覽器就能玩。目前可玩：塔防遊戲 DAYWAR ver.S。',
    lead: '同一個站裡可以玩的遊戲。新的會列在這裡。',
    body: gamesBody(), head: STAGE_JS
  }),
  'privacy.html': page({
    file: 'privacy.html', title: PRIVACY.title, description: PRIVACY.description,
    body: sections(PRIVACY.sections) + updated(PRIVACY.updated)
  }),
  'terms.html': page({
    file: 'terms.html', title: TERMS.title, description: TERMS.description, lead: TERMS.lead,
    body: sections(TERMS.sections) + updated(TERMS.updated)
  }),
  'contact.html': page({ file: 'contact.html', title: CONTACT.title, description: CONTACT.description, lead: CONTACT.lead, body: sections(CONTACT.sections) }),
  'robots.txt': 'User-agent: *\nAllow: /\n\nSitemap: ' + SITE_URL + '/sitemap.xml\nSitemap: ' + SITE_URL + '/vers/sitemap.xml\n',
  'sitemap.xml': '<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
    + SITEMAP.map(f => '  <url><loc>' + esc(SITE_URL + '/' + f) + '</loc></url>').join('\n')
    + '\n</urlset>\n'
};

rmSync(dist, { recursive: true, force: true });
mkdirSync(dist + 'assets/platform', { recursive: true });
for (const [name, text] of Object.entries(out)) writeFileSync(dist + name, text);
for (const f of ['logo-sprite.png', 'game-card-daywar.png', 'game-thumb-daywar.png', 'game-thumb-gomoku.png']) copyFileSync(fileURLToPath(here('./assets/' + f)), dist + 'assets/platform/' + f);

// Build-time assertions: the picker must link every playable game and the legal pages must keep their copy.
const idx = out['index.html'];
for (const g of GAMES) if (!idx.includes('href="' + g.href + '"')) throw new Error('index.html missing game link ' + g.href);
// Unreleased games: one "more games" strip, no placeholder card and no disabled button.
if ((idx.match(/class="sc-soon-strip">/g) || []).length !== 1 || !idx.includes('<li class="sc-soon-strip">' + SOON + '</li>')) throw new Error('index.html "more games" strip missing');
if (/即將推出|disabled/.test(idx)) throw new Error('index.html must not show a placeholder card or a disabled button');
// No login in this phase (platform accounts come later): no login button, panel or field anywhere.
for (const [f, html] of Object.entries(out)) {
  if (!/\.html$/.test(f)) continue;
  const header = html.slice(html.indexOf('<header'), html.indexOf('</header>'));
  if (/登入|<button/.test(header) || /<input|<form/.test(html)) throw new Error(f + ' must not carry login UI yet');
}
// Shared chrome on every page: wordmark -> /, exactly one <h1>, the three legal / contact links in the footer.
for (const f of ['index.html', 'privacy.html', 'terms.html', 'contact.html']) {
  const html = out[f];
  if (!html.includes('class="sc-brandmark" href="/"')) throw new Error(f + ' wordmark must link to /');
  if ((html.match(/<h1[\s>]/g) || []).length !== 1) throw new Error(f + ' should have exactly one <h1>');
  for (const p of FOOTER) if (!html.includes('href="/' + p.file + '"')) throw new Error(f + ' footer missing ' + p.file);
}
if (!idx.includes("location.replace('/vers/#stage')")) throw new Error('index.html missing the #stage redirect');
for (const f of ['privacy.html', 'terms.html', 'contact.html']) if (/adsbygoogle|pagead|DayWar/.test(out[f])) throw new Error(f + ' has ad code or an old brand string');
if (!out['contact.html'].includes('mailto:kksjkdkk9933@gmail.com')) throw new Error('contact.html lost the public email');

console.log('platform build: wrote ' + Object.keys(out).join(', ') + ' (SITE_URL=' + SITE_URL + ')');
