// Platform static site: game picker (index.html) + privacy / terms / contact + login (login.html) + sponsor (sponsor.html)
// + robots.txt / sitemap.xml.
// Zero dependencies. Writes ../dist/ (platform/dist locally, /build/dist in the Docker build).
// Chrome (header, footer, page and card styles, theme) is the shared single source in shared/site-chrome/, the same
// files games/vers uses; the Docker build copies that folder next to platform/ (platform/Dockerfile).
import { readFileSync, writeFileSync, mkdirSync, copyFileSync, rmSync } from 'node:fs';
import { createHash } from 'node:crypto';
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
// account.css (platform only: header account slot, login panel, nickname dialog) follows the shared chrome.
const CSS = readFileSync(new URL('chrome.css', SHARED), 'utf8') + '\n' + readFileSync(new URL('theme-platform.css', SHARED), 'utf8')
  + '\n' + readFileSync(here('./account.css'), 'utf8');

// Account scripts, served from /assets/platform/ with a content hash in the URL (that path is cached for a day).
// account-client.js is the shared client in shared/account-client/ (the Docker build copies it next to platform/).
const ACCOUNT_CLIENT_SRC = readFileSync(here('../../shared/account-client/account-client.js'), 'utf8');
const shortHash = t => createHash('sha256').update(t).digest('hex').slice(0, 10);
const CLIENT_VERSION = shortHash(ACCOUNT_CLIENT_SRC);
// Pin the client import to its hashed URL so a new client never meets a cached page script (and vice versa).
const pinClient = t => t.replace("from './account-client.js';", "from './account-client.js?v=" + CLIENT_VERSION + "';");
const SCRIPTS = {
  'account-client.js': ACCOUNT_CLIENT_SRC,
  'account-ui.js': pinClient(readFileSync(here('./account-ui.js'), 'utf8')),
  'login.js': pinClient(readFileSync(here('./login.js'), 'utf8')),
  'sponsor.js': pinClient(readFileSync(here('./sponsor.js'), 'utf8'))
};
const scriptTag = name => '<script type="module" src="' + ASSETS + name + '?v=' + shortHash(SCRIPTS[name]) + '"></script>';

// Platform-level navigation only; the header's right side is the account slot. Each game keeps its own navigation
// under its own path.
const FOOTER = [
  { file: 'privacy.html', label: '隱私權政策' },
  { file: 'terms.html', label: '服務條款' },
  { file: 'contact.html', label: '聯絡我們' },
  // Sponsorship (moved here from DAYWAR ver.S, 2026-12-15): a quiet footer link on every page.
  { file: 'sponsor.html', label: '贊助' }
];
// login.html is deliberately absent (noindex).
const SITEMAP = ['', 'verc/', 'privacy.html', 'terms.html', 'contact.html', 'sponsor.html'];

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
    // Its own static container, same game backend and platform account as ver.S.
    id: 'verc',
    name: 'DAYWAR ver.C',
    description: '把車開出停車場，讓輸送帶上的人搭上同色的車。',
    media: '<img src="' + ASSETS + 'game-card-verc.png" width="780" height="438" alt="DAYWAR ver.C 遊戲畫面">',
    href: '/verc/'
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

// Header: the wordmark and, on the right, the account slot. Static HTML holds the 贊助 link (site owner ruling: in
// the header, right beside the nickname, signed in or out) and the low-key "登入" link (works without JS);
// account-ui.js swaps in the nickname chip after them when signed in. The login page itself has no slot. No drawer.
const headerSponsor = (file) => '<a class="sc-btn sc-btn--ghost pf-sponsor" href="/sponsor.html"'
  + (file === 'sponsor.html' ? ' aria-current="page"' : '') + '>贊助</a>';
const ACCOUNT_LOGIN = '<a class="sc-btn sc-btn--ghost" href="/login.html" data-acct-login>登入</a>';
const accountSlot = (file) => '<div class="sc-header-actions pf-acct" data-acct>' + headerSponsor(file) + ACCOUNT_LOGIN + '</div>';
function chrome(file, account) {
  const cur = file === '' ? ' aria-current="page"' : '';
  return `<a class="sc-skip" href="#main">跳到主要內容</a>
<header class="sc-header">
  <div class="sc-header__inner">
    <a class="sc-brandmark" href="/"${cur} aria-label="DAYWAR 所有遊戲" title="所有遊戲">${SITE}</a>
    ${account ? accountSlot(file) : ''}
  </div>
</header>`;
}

function page({ file, title, fullTitle, description, lead, body, head = '', account = true, script = 'account-ui.js' }) {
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
${scriptTag(script)}
</head>
<body class="sc-doc">
${chrome(file, account)}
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

// Login / register panel (design-mockups/platform.html "登入 / 註冊"). No password-reset flow, no guest option.
function loginBody() {
  return `<section aria-label="登入或註冊">
<div class="pf-auth-panel" data-mode="login">
<div class="pf-seg" role="radiogroup" aria-label="登入或註冊">
<input class="sc-sr-only" type="radio" name="authmode" id="m-login" value="login" checked><label for="m-login">登入</label>
<input class="sc-sr-only" type="radio" name="authmode" id="m-reg" value="register"><label for="m-reg">註冊</label>
</div>
<form id="auth-form" novalidate>
<div class="pf-field">
<label for="f-email">Email</label>
<input id="f-email" name="email" type="email" inputmode="email" autocomplete="email" placeholder="you@example.com" aria-describedby="f-email-err">
<p class="field-error" id="f-email-err" role="alert"></p>
</div>
<div class="pf-field pf-only-login">
<label for="f-pw">密碼</label>
<input id="f-pw" name="password" type="password" autocomplete="current-password" aria-describedby="f-pw-err f-pw-help">
<p class="field-error" id="f-pw-err" role="alert"></p>
<p class="pf-hint" id="f-pw-help">忘記密碼時，目前請透過<a class="sc-inline-link" href="/contact.html">聯絡我們</a>處理。</p>
</div>
<div class="pf-field pf-only-reg">
<label for="f-pw-new">密碼</label>
<input id="f-pw-new" name="new-password" type="password" autocomplete="new-password" aria-describedby="f-pw-new-err f-pw-new-help">
<p class="field-error" id="f-pw-new-err" role="alert"></p>
<p class="pf-hint" id="f-pw-new-help">8 到 72 個字元。</p>
</div>
<div class="pf-consent pf-only-reg">
<input class="sc-sr-only pf-check-input" type="checkbox" id="f-consent" name="consent" aria-describedby="f-consent-err">
<label class="pf-check" for="f-consent"><span>我已閱讀並同意<a class="sc-inline-link" href="/terms.html" target="_blank" rel="noopener">服務條款</a>與<a class="sc-inline-link" href="/privacy.html" target="_blank" rel="noopener">隱私權政策</a>。</span></label>
<p class="field-error" id="f-consent-err" role="alert"></p>
</div>
<p class="field-error pf-form-error" id="f-form-err" role="alert"></p>
<button class="sc-btn sc-btn--primary sc-btn--block" id="f-submit" type="submit">登入</button>
</form>
<div data-google hidden>
<div class="pf-auth-or">或</div>
<div class="pf-google-btn" id="g-btn" aria-label="使用 Google 繼續"></div>
</div>
<p class="pf-auth-note">沒登入也能玩，但成績不會保留。</p>
</div>
</section>`;
}

// Home page entry: one quiet strip under the game list (no ad on the platform pages; never tied to ads in a game).
const SPONSOR_HOME = '<section class="pf-sp-home" aria-label="贊助">\n<p>喜歡這裡的遊戲，可以贊助作者。</p>\n'
  + '<a class="sc-btn sc-btn--ghost" href="/sponsor.html">贊助</a>\n</section>';

// Sponsor page. Static HTML: every state's panel, all hidden except the loading line; sponsor.js picks one.
// Signed out -> sign-in link that returns here; closed (no merchant id) -> "not open"; signed in -> name preview and
// plans (AIO mode) or the streamer-link panel (DONATE mode: nickname to type as the patron name, copy button, inline
// rename when the nickname is a system default, link to ECPay in a new tab); ?order= -> the AIO order's result in the
// status line. No email, no amounts beyond the plans themselves.
function sponsorBody() {
  return `<div class="pf-sp" data-sp>
<p class="pf-sp-result" data-sp-result role="status" aria-live="polite"></p>
<section class="pf-sp-panel" data-sp-loading><p>載入中…</p><noscript><p>這個頁面需要開啟 JavaScript。</p></noscript></section>
<section class="pf-sp-panel" data-sp-off hidden>
<h2>贊助目前尚未開放</h2>
<p>開放後會在這裡公布，謝謝你的心意。</p>
</section>
<section class="pf-sp-panel" data-sp-signed-out hidden>
<h2><img class="pf-sp-icon" src="${ASSETS}icon-sponsor-1x.png" srcset="${ASSETS}icon-sponsor-2x.png 2x" width="32" height="32" alt="">登入後就能贊助</h2>
<p>贊助會記在你的帳號上，排行榜的名字會掛上名框。</p>
<a class="sc-btn sc-btn--primary" href="/login.html?next=%2Fsponsor.html">登入</a>
</section>
<section class="pf-sp-panel" data-sp-me hidden aria-labelledby="sp-me-title">
<h2 id="sp-me-title">你在排行榜上的名字</h2>
<div class="pf-sp-preview"><span class="pf-sp-frame" data-sp-frame data-tier="0"><span class="pf-sp-name" data-sp-name></span></span><span class="sc-sr-only" data-sp-frame-sr></span></div>
<p data-sp-frame-text></p>
</section>
<section class="pf-sp-panel" data-sp-plans hidden aria-labelledby="sp-plans-title">
<h2 id="sp-plans-title"><img class="pf-sp-icon" src="${ASSETS}icon-sponsor-1x.png" srcset="${ASSETS}icon-sponsor-2x.png 2x" width="32" height="32" alt="">選一個方案，請作者吃點東西</h2>
<form id="sp-form" novalidate>
<fieldset class="pf-sp-plans"><legend>贊助方案</legend><div data-sp-plan-list style="display:contents"></div></fieldset>
<p class="field-error pf-form-error" id="sp-form-err" role="alert"></p>
<button class="sc-btn sc-btn--primary sc-btn--block" id="sp-submit" type="submit">前往綠界付款</button>
<p class="pf-sp-note">將開啟綠界（ECPay）付款頁面。贊助不會換成遊戲裡的金幣或道具。</p>
</form>
</section>
<section class="pf-sp-panel" data-sp-donate hidden aria-labelledby="sp-donate-title">
<h2 id="sp-donate-title"><img class="pf-sp-icon" src="${ASSETS}icon-sponsor-1x.png" srcset="${ASSETS}icon-sponsor-2x.png 2x" width="32" height="32" alt="">贊助前，先記住你的暱稱</h2>
<p>在綠界贊助頁的「贊助者名稱」填上這個暱稱，一字不差，名框才會掛到你的帳號上。</p>
<div class="pf-sp-nick">
<span class="pf-sp-nick__value" data-sp-nick></span>
<span class="pf-sp-nick__actions">
<button class="sc-btn sc-btn--ghost" id="sp-copy" type="button">複製暱稱</button>
<button class="sc-btn sc-btn--ghost" id="sp-rename-open" type="button" aria-expanded="false" aria-controls="sp-rename">改暱稱</button>
</span>
</div>
<p class="pf-hint" data-sp-copied role="status" aria-live="polite"></p>
<div class="pf-sp-rename" id="sp-rename" data-sp-rename hidden>
<p class="pf-sp-warn" data-sp-default-warn hidden>這是系統給的預設暱稱，很多人都長這樣，綠界那邊認不出是你。先換一個自己的暱稱，再去贊助。</p>
<form id="sp-nick-form" novalidate>
<div class="pf-field">
<label for="sp-nick-input">新暱稱</label>
<input id="sp-nick-input" name="nickname" type="text" maxlength="12" autocomplete="nickname" aria-describedby="sp-nick-err sp-nick-help">
<p class="pf-hint" id="sp-nick-help">最多 12 個字。站內每款遊戲的排行榜都會顯示這個暱稱。</p>
<p class="field-error" id="sp-nick-err" role="alert"></p>
</div>
<button class="sc-btn sc-btn--primary" id="sp-nick-save" type="submit">儲存暱稱</button>
</form>
</div>
<a class="sc-btn sc-btn--primary sc-btn--block pf-sp-go" id="sp-go" target="_blank" rel="noopener" role="link" aria-disabled="true">前往綠界贊助頁</a>
<p class="field-error pf-form-error" id="sp-go-err" role="alert"></p>
<p class="pf-sp-note">綠界（ECPay）贊助頁會在新分頁開啟。付款確認後名框才會掛上，可能要等你下一次進入遊戲時才會出現。贊助不會換成遊戲裡的金幣或道具。</p>
<p class="pf-sp-note">暱稱和別人重複、或填錯時，名框不會自動掛上，可以透過<a class="sc-inline-link" href="/contact.html">聯絡我們</a>處理。</p>
</section>
</div>`;
}

const updated = d => '\n<p class="sc-meta sc-section">最後更新：<time datetime="' + esc(d) + '">' + esc(d) + '</time></p>';

const out = {
  'index.html': page({
    file: '', title: '遊戲', fullTitle: 'DAYWAR｜網頁小遊戲',
    description: 'DAYWAR 是個人創作的網頁遊戲站，打開瀏覽器就能玩。目前可玩：塔防遊戲 DAYWAR ver.S。',
    lead: '同一個站裡可以玩的遊戲。新的會列在這裡。',
    body: gamesBody() + '\n' + SPONSOR_HOME, head: STAGE_JS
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
  // GOOGLE_CLIENT_ID is written into the meta tag at container start (platform/docker-entrypoint.sh), like the game.
  'login.html': page({
    file: 'login.html', title: '登入 / 註冊', description: '登入或註冊 DAYWAR 帳號。',
    lead: '一個帳號，通用站內所有遊戲。', body: loginBody(), account: false, script: 'login.js',
    head: '<meta name="robots" content="noindex">\n<meta name="google-client-id" content="__GOOGLE_CLIENT_ID__">'
  }),
  'sponsor.html': page({
    file: 'sponsor.html', title: '贊助', description: '贊助 DAYWAR 的作者。',
    lead: '贊助會記在你的帳號上，站內每款遊戲的排行榜都看得到你的名框。', body: sponsorBody(), script: 'sponsor.js',
    head: scriptTag('account-ui.js')
  }),
  'robots.txt': 'User-agent: *\nAllow: /\n\nSitemap: ' + SITE_URL + '/sitemap.xml\nSitemap: ' + SITE_URL + '/vers/sitemap.xml\n',
  'sitemap.xml': '<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
    + SITEMAP.map(f => '  <url><loc>' + esc(SITE_URL + '/' + f) + '</loc></url>').join('\n')
    + '\n</urlset>\n'
};

rmSync(dist, { recursive: true, force: true });
mkdirSync(dist + 'assets/platform', { recursive: true });
for (const [name, text] of Object.entries(out)) writeFileSync(dist + name, text);
for (const f of ['logo-sprite.png', 'game-card-daywar.png', 'game-card-verc.png', 'game-thumb-daywar.png', 'game-thumb-gomoku.png',
  'icon-sponsor-1x.png', 'icon-sponsor-2x.png', 'sponsor-frame-9slice-1x.png', 'sponsor-frame-9slice-2x.png',
  't2-fx-sheet-1x.png', 't2-fx-sheet-2x.png']) copyFileSync(fileURLToPath(here('./assets/' + f)), dist + 'assets/platform/' + f);
for (const [name, text] of Object.entries(SCRIPTS)) writeFileSync(dist + 'assets/platform/' + name, text);

// Build-time assertions: the picker must link every playable game and the legal pages must keep their copy.
const idx = out['index.html'];
for (const g of GAMES) if (!idx.includes('href="' + g.href + '"')) throw new Error('index.html missing game link ' + g.href);
// Unreleased games: one "more games" strip, no placeholder card and no disabled button.
if ((idx.match(/class="sc-soon-strip">/g) || []).length !== 1 || !idx.includes('<li class="sc-soon-strip">' + SOON + '</li>')) throw new Error('index.html "more games" strip missing');
if (/即將推出|disabled/.test(idx)) throw new Error('index.html must not show a placeholder card or a disabled button');
// Account UI. Home and the three legal / contact pages: the header carries exactly the low-key login link to
// /login.html (the chip is built by account-ui.js), and no page other than login.html has a form or a field.
for (const f of ['index.html', 'privacy.html', 'terms.html', 'contact.html', 'sponsor.html']) {
  const html = out[f];
  const header = html.slice(html.indexOf('<header'), html.indexOf('</header>'));
  if (!header.includes(accountSlot(f))) throw new Error(f + ' header must carry the account slot with the 贊助 and login links');
  if ((header.match(/登入/g) || []).length !== 1 || /<button|<input|<form/.test(header)) throw new Error(f + ' header: only the login link, no buttons or fields');
  if (f !== 'sponsor.html' && /<input|<form/.test(html)) throw new Error(f + ' must not carry a form or a field');
  if (!html.includes(scriptTag('account-ui.js'))) throw new Error(f + ' must load account-ui.js');
}
// Login page: one form, the approved copy, no password-reset flow, no guest option, never indexed, Google id injected
// at start-up only.
{
  const html = out['login.html'];
  const header = html.slice(html.indexOf('<header'), html.indexOf('</header>'));
  if (/data-acct|登入/.test(header)) throw new Error('login.html header must not carry the account slot');
  if ((html.match(/<form[\s>]/g) || []).length !== 1) throw new Error('login.html must have exactly one form');
  for (const s of ['id="m-login"', 'id="m-reg"', 'id="f-email"', 'autocomplete="current-password"', 'autocomplete="new-password"',
    'type="checkbox" id="f-consent"', 'href="/terms.html"', 'href="/privacy.html"', 'class="field-error"',
    '沒登入也能玩，但成績不會保留。', '<a class="sc-inline-link" href="/contact.html">聯絡我們</a>',
    '<meta name="robots" content="noindex">', '<meta name="google-client-id" content="__GOOGLE_CLIENT_ID__">', scriptTag('login.js')]) {
    if (!html.includes(s)) throw new Error('login.html missing ' + s);
  }
  if (/忘記密碼？|重設密碼|訪客|guest/i.test(html)) throw new Error('login.html must not offer password reset or a guest option');
  if (out['sitemap.xml'].includes('login.html')) throw new Error('sitemap.xml must not list login.html');
}
// Player-facing copy rules (CLAUDE.md, ECPay ruling D52): no tier adjectives, no ad-nudging words, and sponsorship is
// never called buying / top-up / exchange / points. 贊助 itself may appear only on the sponsor page and its script, in
// the header and footer links, the home-page strip and the shared client's messages; nowhere near ad code.
const SPONSOR_OK = new Set(['sponsor.html', 'sponsor.js', 'account-client.js', 'terms.html', 'privacy.html', 'contact.html']);
const FOOTER_SPONSOR = '<a href="/sponsor.html">贊助</a>';
const HEADER_SPONSOR = headerSponsor('');
for (const [f, text] of Object.entries({ ...out, ...SCRIPTS })) {
  if (!/\.(html|js)$/.test(f)) continue;
  const m = text.match(/經典|特殊|基本|進階|普通|困難|支持我們/);
  if (m) throw new Error(f + ' contains the forbidden word ' + m[0]);
  // In-game coins may be "bought" in the shop (terms); sponsorship copy never uses these words.
  const sp = (f === 'sponsor.html' || f === 'sponsor.js' ? text : SPONSOR_HOME).match(/購買|儲值|兌換|點數/);
  if (sp) throw new Error(f + ' sponsorship copy contains ' + sp[0]);
  if (SPONSOR_OK.has(f)) continue;
  const rest = text.split(FOOTER_SPONSOR).join('').split(SPONSOR_HOME).join('').split(HEADER_SPONSOR).join('');
  if (/贊助/.test(rest)) throw new Error(f + ' mentions 贊助 outside the sponsor page, header and footer links and home strip');
}
for (const [f, text] of Object.entries(out)) {
  if (/贊助/.test(text) && /adsbygoogle|pagead|adBreak/.test(text)) throw new Error(f + ' puts 贊助 next to ad code');
}
// Sponsor page: no ECPay key material and no form fields of its own beyond the plan picker; home links to it.
{
  const html = out['sponsor.html'] + SCRIPTS['sponsor.js'];
  if (/pwFHCqoQZGmho4w6|EkRm7iFT261dpevs|HashKey|HashIV/i.test(html)) throw new Error('sponsor page must not carry ECPay key material');
  // DONATE mode: the streamer link is opened only after the host allow-list check, never with an opener.
  if (!/const DONATE_HOSTS = \['p\.ecpay\.com\.tw', 'payment\.ecpay\.com\.tw'\]/.test(SCRIPTS['sponsor.js'])) throw new Error('sponsor.js must keep the donate host allow-list');
  if (/@[a-z0-9-]+\.[a-z]/i.test(out['sponsor.html'].replace(/https?:\/\/[^"']+/g, ''))) throw new Error('sponsor.html must not show an email address');
  for (const s of ['href="/login.html?next=%2Fsponsor.html"', 'data-sp-off', 'data-sp-signed-out', 'data-sp-plans', 'data-sp-result', 'role="status"',
    'data-sp-donate', 'id="sp-go" target="_blank" rel="noopener"', 'id="sp-nick-form"']) {
    if (!out['sponsor.html'].includes(s)) throw new Error('sponsor.html missing ' + s);
  }
  if (!idx.includes('href="/sponsor.html"')) throw new Error('index.html must link to the sponsor page');
}
// Access tokens stay in memory: no script may touch web storage.
const stripComments = t => t.replace(/^\s*\/\/.*$/gm, '').replace(/\/\*[\s\S]*?\*\//g, '');
for (const [f, text] of Object.entries(SCRIPTS)) if (/localStorage|sessionStorage|indexedDB|document\.cookie/.test(stripComments(text))) throw new Error(f + ' must not use web storage');
// Shared chrome on every page: wordmark -> /, exactly one <h1>, the three legal / contact links in the footer.
for (const f of ['index.html', 'privacy.html', 'terms.html', 'contact.html', 'login.html', 'sponsor.html']) {
  const html = out[f];
  if (!html.includes('class="sc-brandmark" href="/"')) throw new Error(f + ' wordmark must link to /');
  if ((html.match(/<h1[\s>]/g) || []).length !== 1) throw new Error(f + ' should have exactly one <h1>');
  for (const p of FOOTER) if (!html.includes('href="/' + p.file + '"')) throw new Error(f + ' footer missing ' + p.file);
}
if (!idx.includes("location.replace('/vers/#stage')")) throw new Error('index.html missing the #stage redirect');
for (const f of ['privacy.html', 'terms.html', 'contact.html', 'login.html', 'sponsor.html']) if (/adsbygoogle|pagead|DayWar/.test(out[f])) throw new Error(f + ' has ad code or an old brand string');
if (!out['contact.html'].includes('mailto:kksjkdkk9933@gmail.com')) throw new Error('contact.html lost the public email');

console.log('platform build: wrote ' + Object.keys(out).join(', ') + ' (SITE_URL=' + SITE_URL + ')');
