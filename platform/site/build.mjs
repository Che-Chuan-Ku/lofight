// Platform static site: game picker (index.html) + privacy / terms / contact + robots.txt / sitemap.xml.
// Zero dependencies. Writes ../dist/ (platform/dist locally, /build/dist in the Docker build).
// Layout and styles are the platform's own copy of games/vers/scripts/build-pages.mjs and
// src/styles/{tokens,site}.css (the two sides are maintained separately; nothing is imported across directories).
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
const FONTS = 'https://fonts.googleapis.com/css2?family=Noto+Sans+TC:wght@500;700&display=swap';
const CSS = readFileSync(here('./styles/tokens.css'), 'utf8') + '\n' + readFileSync(here('./styles/site.css'), 'utf8');

// Platform-level navigation only; each game keeps its own navigation under its own path.
const PRIMARY = [
  { file: '', label: '首頁' },
  { file: 'contact.html', label: '聯絡我們' }
];
const FOOTER = [
  { file: 'privacy.html', label: '隱私權政策' },
  { file: 'terms.html', label: '服務條款' },
  { file: 'contact.html', label: '聯絡我們' }
];
const SITEMAP = ['', 'privacy.html', 'terms.html', 'contact.html'];

// Card shape: { id, name, description, thumbnail, href, comingSoon }. Add one entry per new game.
const GAMES = [
  {
    id: 'vers',
    name: 'DAYWAR ver.S',
    description: 'DAYWAR ver.S 是一款打開瀏覽器就能玩的塔防遊戲。',
    thumbnail: ASSETS + 'game-thumb-daywar.png',
    href: '/vers/',
    comingSoon: false
  },
  {
    // Separate app (its own containers and accounts), served under /gomoku/ by the edge gateway.
    id: 'gomoku',
    name: '五子棋 Gomoku',
    description: '15×15 棋盤的五子棋，可以同機雙人、線上連線，也能單人闖關。',
    thumbnail: ASSETS + 'game-thumb-gomoku.png',
    href: '/gomoku',
    comingSoon: false
  },
  {
    id: 'coming-soon',
    name: null,
    description: '尚未公開，敬請期待。',
    thumbnail: null,
    href: null,
    comingSoon: true
  }
];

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
  return '<article class="article"' + idAttr + '>\n<h2>' + esc(title) + '</h2>\n' + inner + '\n</article>';
}
function subnav(items) {
  return '<nav class="subnav" aria-label="本頁目錄">' + items.map(s => '<a href="#' + esc(s.id) + '">' + esc(s.h) + '</a>').join('') + '</nav>';
}
function sections(list) {
  const items = list.map((s, i) => ({ ...s, id: s.id || ('sec-' + i) }));
  return subnav(items) + '\n' + items.map(s => panel(s.h, (s.blocks || []).map(block).join('\n'), s.id)).join('\n');
}

function linkList(items, file) {
  return items.map(p => {
    const cur = p.file === file ? ' aria-current="page"' : '';
    return '<a href="' + href(p.file) + '"' + cur + '>' + esc(p.label) + '</a>';
  }).join('\n');
}
function footerNav(file) {
  return '<div class="foot-row">' + FOOTER.map(p => {
    const cur = p.file === file ? ' aria-current="page"' : '';
    return '<a href="' + href(p.file) + '"' + cur + '>' + esc(p.label) + '</a>';
  }).join('') + '</div>';
}
const DRAWER_JS = `<script>
(function () {
  var btn = document.querySelector('.menu-btn');
  var drawer = document.getElementById('site-drawer');
  if (!btn || !drawer) return;
  btn.addEventListener('click', function () {
    var open = drawer.classList.toggle('open');
    btn.setAttribute('aria-expanded', open ? 'true' : 'false');
    btn.setAttribute('aria-label', open ? '關閉選單' : '開啟選單');
  });
})();
</script>`;
// Old links such as /#stage pointed at the game home; send them to the game now living under /vers/.
const STAGE_JS = `<script>if (location.hash === '#stage') location.replace('/vers/#stage');</script>`;

function chrome(file) {
  return `<a class="skip" href="#content">跳到內容</a>
<header class="site-header">
  <div class="header-inner">
    <a class="brand" href="/"><img class="brand-sprite" src="${ASSETS}logo-sprite.png" width="32" height="32" alt="">${SITE}</a>
    <nav class="nav-primary" aria-label="主要">
${linkList(PRIMARY, file)}
    </nav>
    <div class="header-actions">
      <button class="menu-btn" type="button" aria-expanded="false" aria-controls="site-drawer" aria-label="開啟選單"><span></span><span></span><span></span></button>
    </div>
  </div>
</header>
<div class="nav-drawer" id="site-drawer">
  <nav aria-label="主要">
${linkList(PRIMARY, file)}
  </nav>
  <nav class="drawer-sub" aria-label="網站資訊">
${linkList(FOOTER.slice(0, 2), file)}
  </nav>
</div>`;
}

function page({ file, title, fullTitle, description, lead, body, mainClass = 'reading', head = '' }) {
  return `<!doctype html>
<html lang="zh-Hant">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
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
<body>
${chrome(file)}
<main class="${mainClass}" id="content">
<h1>${esc(title)}</h1>
${lead ? '<p class="lead">' + esc(lead) + '</p>' : ''}
${body}
</main>
<footer class="site-footer">
<nav aria-label="網站資訊">
${footerNav(file)}
</nav>
<p>© ${SITE}</p>
</footer>
${DRAWER_JS}
</body>
</html>
`;
}

function gamesBody() {
  const cards = GAMES.map(g => {
    if (g.comingSoon) {
      return '<li><article class="game-card game-card--soon"><div class="game-card__thumb"><span class="game-card__soon-mark">即將推出</span></div><h2>即將推出</h2><p>' + esc(g.description) + '</p><button class="btn-cta" type="button" disabled aria-disabled="true">開始玩</button></article></li>';
    }
    return '<li><article class="game-card"><div class="game-card__thumb"><img src="' + esc(g.thumbnail) + '" width="224" height="126" alt="' + esc(g.name) + ' 遊戲畫面縮圖"></div><h2>' + esc(g.name) + '</h2><p>' + esc(g.description) + '</p><a class="btn-cta" href="' + esc(g.href) + '">開始玩</a></article></li>';
  }).join('\n');
  return '<ul class="games-grid">\n' + cards + '\n</ul>';
}

const updated = d => '\n<p class="updated">最後更新：<time datetime="' + esc(d) + '">' + esc(d) + '</time></p>';

const out = {
  'index.html': page({
    file: '', title: '遊戲', fullTitle: 'DAYWAR｜網頁小遊戲', mainClass: 'games',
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
for (const f of ['logo-sprite.png', 'game-thumb-daywar.png', 'game-thumb-gomoku.png']) copyFileSync(fileURLToPath(here('./assets/' + f)), dist + 'assets/platform/' + f);

// Build-time assertions: the picker must link every playable game and the legal pages must keep their copy.
const idx = out['index.html'];
for (const g of GAMES.filter(g => !g.comingSoon)) if (!idx.includes('href="' + g.href + '"')) throw new Error('index.html missing game link ' + g.href);
if (!idx.includes('即將推出') || !idx.includes('disabled')) throw new Error('index.html placeholder card missing');
if (!idx.includes("location.replace('/vers/#stage')")) throw new Error('index.html missing the #stage redirect');
for (const f of ['privacy.html', 'terms.html', 'contact.html']) if (/adsbygoogle|pagead|DayWar/.test(out[f])) throw new Error(f + ' has ad code or an old brand string');
if (!out['contact.html'].includes('mailto:kksjkdkk9933@gmail.com')) throw new Error('contact.html lost the public email');

console.log('platform build: wrote ' + Object.keys(out).join(', ') + ' (SITE_URL=' + SITE_URL + ')');
