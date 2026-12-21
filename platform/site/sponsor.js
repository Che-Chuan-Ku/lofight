// Sponsor page (/sponsor.html). Two modes, chosen by the account service (GET /sponsor -> mode):
// - AIO: pick a plan -> form POST to ECPay -> ECPay sends the browser back here with ?order=<MerchantTradeNo> and the
//   page shows that order's result.
// - DONATE: the ECPay streamer payment link opens in a new tab; the sponsor types their platform nickname as the patron
//   name and the service matches the notification to the account by that nickname. A system default nickname
//   ("勇者" + 3 digits) identifies nobody, so the link stays blocked until the player renames inline (PATCH /me).
// Signed-out visitors get a sign-in link that returns here. Sponsorship is bound to the platform account; the game
// frames follow the token claim sponsorTier.
import * as acct from './account-client.js';

// One line per plan id (account service sponsor.plans); an unknown id shows only its amount.
const LINES = {
  TWD_10: '請作者喝杯麥香，續命一個下午。',
  TWD_50: '1+1 自由配，作者今天不挨餓。',
  TWD_120: '雞腿大便當一個。吃飽了，才有力氣修 bug。',
  TWD_200: '你的 Token，會變成下一款遊戲。'
};
const ORDER = /^DW[0-9A-Z]{18}$/;
// The streamer link may only be opened when it is https on an ECPay payment host (no credentials, no port).
const DONATE_HOSTS = ['p.ecpay.com.tw', 'payment.ecpay.com.tw'];
// Same rule as the account service (NicknameRules): NFKC, trim, lower case; default = "勇者" + exactly 3 digits.
const DEFAULT_NAME = /^勇者[0-9]{3}$/;
const RECHECK_MS = 30 * 1000;
const POLL_MS = 3000;
const POLL_MAX = 10;

const $ = (sel) => document.querySelector(sel);
const root = $('[data-sp]');
const panels = {
  loading: $('[data-sp-loading]'),
  off: $('[data-sp-off]'),
  signedOut: $('[data-sp-signed-out]'),
  me: $('[data-sp-me]'),
  plans: $('[data-sp-plans]'),
  donate: $('[data-sp-donate]')
};
const result = $('[data-sp-result]');
const planList = $('[data-sp-plan-list]');
const form = $('#sp-form');
const submit = $('#sp-submit');
const formError = $('#sp-form-err');

const params = new URLSearchParams(location.search);
const orderNo = ORDER.test(params.get('order') || '') ? params.get('order') : null;

function show(names) {
  Object.entries(panels).forEach(([k, el]) => { if (el) el.hidden = !names.includes(k); });
}

function setResult(kind, text) {
  result.dataset.kind = kind;
  result.textContent = text;
}

const FRAME_TEXT = ['目前還沒有名框。', '你的名字已經掛上名框。', '你的名字已經掛上會動的名框。'];
function renderMe(account) {
  const tier = account ? account.sponsorTier : 0;
  const frame = $('[data-sp-frame]');
  frame.dataset.tier = String(tier);
  $('[data-sp-name]').textContent = account ? account.nickname : '';
  $('[data-sp-frame-text]').textContent = FRAME_TEXT[tier] || FRAME_TEXT[0];
  $('[data-sp-frame-sr]').textContent = tier > 0 ? '（名框等級 ' + tier + '）' : '';
}

function renderPlans(plans) {
  planList.textContent = '';
  plans.forEach((p, i) => {
    const wrap = document.createElement('div');
    wrap.className = 'pf-sp-plan';
    const input = document.createElement('input');
    input.type = 'radio';
    input.name = 'plan';
    input.id = 'sp-plan-' + p.id;
    input.value = p.id;
    if (i === 0) input.checked = true;
    const label = document.createElement('label');
    label.htmlFor = input.id;
    const amt = document.createElement('span');
    amt.className = 'pf-sp-amt';
    amt.textContent = 'NT$' + p.amountTwd;
    label.appendChild(amt);
    if (LINES[p.id]) {
      const line = document.createElement('span');
      line.className = 'pf-sp-line';
      line.textContent = LINES[p.id];
      label.appendChild(line);
    }
    wrap.append(input, label);
    planList.appendChild(wrap);
  });
}

function setBusy(busy) {
  submit.classList.toggle('is-loading', busy);
  if (busy) submit.setAttribute('aria-busy', 'true'); else submit.removeAttribute('aria-busy');
  submit.textContent = busy ? '前往綠界中…' : '前往綠界付款';
}

/** Same-tab form POST to the ECPay cashier with the server-signed fields. */
function goToEcpay(checkout) {
  const url = new URL(checkout.action);
  if (url.protocol !== 'https:' || !/(^|\.)ecpay\.com\.tw$/.test(url.hostname)) throw new Error('checkout host');
  const f = document.createElement('form');
  f.method = 'POST';
  f.action = url.href;
  f.acceptCharset = 'UTF-8';
  f.hidden = true;
  Object.entries(checkout.fields).forEach(([name, value]) => {
    const input = document.createElement('input');
    input.type = 'hidden';
    input.name = name;
    input.value = value;
    f.appendChild(input);
  });
  document.body.appendChild(f);
  f.submit();
}

form.addEventListener('submit', async (e) => {
  e.preventDefault();
  formError.textContent = '';
  const picked = form.querySelector('input[name="plan"]:checked');
  if (!picked) { formError.textContent = '請選擇一個贊助方案。'; return; }
  setBusy(true);
  try {
    const order = await acct.createSponsorOrder(picked.value);
    goToEcpay(order.checkout);
  } catch (err) {
    setBusy(false);
    if (err instanceof acct.AccountError && err.code === 'act023') formError.textContent = '贊助方式已更新，請重新整理頁面。';
    else formError.textContent = err instanceof acct.AccountError ? acct.describeError(err) : '系統忙碌中，請稍後再試。';
  }
});
// Coming back with the browser's back button from ECPay restores this page from the bfcache: reset the button.
window.addEventListener('pageshow', (e) => { if (e.persisted) setBusy(false); });

// ---- DONATE mode ------------------------------------------------------------------------------------------------

const nickValue = $('[data-sp-nick]');
const copyBtn = $('#sp-copy');
const copied = $('[data-sp-copied]');
const renameBox = $('[data-sp-rename]');
const renameOpen = $('#sp-rename-open');
const defaultWarn = $('[data-sp-default-warn]');
const nickForm = $('#sp-nick-form');
const nickInput = $('#sp-nick-input');
const nickErr = $('#sp-nick-err');
const nickSave = $('#sp-nick-save');
const goLink = $('#sp-go');
const goErr = $('#sp-go-err');
let donateUrl = null;
let mode = null;

function donateUrlAllowed(url) {
  if (typeof url !== 'string') return false;
  let u;
  try { u = new URL(url); } catch (err) { return false; }
  return u.protocol === 'https:' && DONATE_HOSTS.includes(u.hostname) && !u.username && !u.password && !u.port;
}

const isDefaultName = (name) => DEFAULT_NAME.test(String(name || '').normalize('NFKC').trim().toLowerCase());

function setRenameOpen(open) {
  renameBox.hidden = !open;
  renameOpen.setAttribute('aria-expanded', open ? 'true' : 'false');
}

/** Nickname line, rename box and the link state follow the current account. */
function renderDonate(account) {
  const nickname = account ? account.nickname : '';
  const blocked = !nickname || isDefaultName(nickname);
  nickValue.textContent = nickname;
  copyBtn.hidden = blocked;
  defaultWarn.hidden = !blocked;
  // A default name must be changed first: the rename box stays open and cannot be closed.
  renameOpen.hidden = blocked;
  if (blocked) setRenameOpen(true);
  const usable = !blocked && donateUrlAllowed(donateUrl);
  if (usable) {
    goLink.href = donateUrl;
    goLink.removeAttribute('aria-disabled');
  } else {
    goLink.removeAttribute('href');
    goLink.setAttribute('aria-disabled', 'true');
  }
  goErr.textContent = !blocked && !donateUrlAllowed(donateUrl) ? '贊助頁面暫時打不開，請稍後再試。' : '';
}

copyBtn.addEventListener('click', async () => {
  const text = nickValue.textContent;
  let ok = false;
  try {
    await navigator.clipboard.writeText(text);
    ok = true;
  } catch (err) {
    // Clipboard API refused (permissions, old browser): select the text so a manual copy is one keystroke away.
    const range = document.createRange();
    range.selectNodeContents(nickValue);
    const sel = window.getSelection();
    sel.removeAllRanges();
    sel.addRange(range);
  }
  copied.textContent = ok ? '已複製「' + text + '」。' : '已選取暱稱，請手動複製。';
});

renameOpen.addEventListener('click', () => {
  const open = renameBox.hidden;
  setRenameOpen(open);
  if (open) {
    nickInput.value = nickValue.textContent;
    nickInput.focus();
  }
});

nickForm.addEventListener('submit', async (e) => {
  e.preventDefault();
  nickErr.textContent = '';
  nickInput.removeAttribute('aria-invalid');
  const next = nickInput.value.trim();
  if (!next) {
    nickErr.textContent = '暱稱需為 1 到 12 個字。';
    nickInput.setAttribute('aria-invalid', 'true');
    return;
  }
  if (isDefaultName(next)) {
    nickErr.textContent = '這個暱稱和系統預設暱稱太像了，換一個吧。';
    nickInput.setAttribute('aria-invalid', 'true');
    return;
  }
  nickSave.classList.add('is-loading');
  nickSave.setAttribute('aria-busy', 'true');
  try {
    const account = await acct.updateNickname(next);
    nickInput.value = '';
    copied.textContent = '暱稱已改成「' + account.nickname + '」。';
    renderDonate(account);
    setRenameOpen(false);
    renameOpen.focus();
  } catch (err) {
    nickErr.textContent = err instanceof acct.AccountError ? acct.describeError(err) : '系統忙碌中，請稍後再試。';
    nickInput.setAttribute('aria-invalid', 'true');
  } finally {
    nickSave.classList.remove('is-loading');
    nickSave.removeAttribute('aria-busy');
  }
});

// Guard the link once more at click time (the attribute could have been tampered with in the page).
goLink.addEventListener('click', (e) => {
  if (!goLink.href || goLink.getAttribute('aria-disabled') === 'true' || !donateUrlAllowed(goLink.href)) {
    e.preventDefault();
  }
});

// Back from the ECPay tab: renew the token (rate-limited) so a confirmed sponsorship shows its frame here.
let lastRecheck = Date.now();
document.addEventListener('visibilitychange', () => {
  if (document.visibilityState !== 'visible' || mode !== 'DONATE' || !acct.getState().loggedIn) return;
  if (Date.now() - lastRecheck < RECHECK_MS) return;
  lastRecheck = Date.now();
  acct.refresh().catch(() => { /* the next renewal picks it up */ });
});

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const fmtDate = (iso) => {
  try {
    return new Intl.DateTimeFormat('zh-TW', { timeZone: 'Asia/Taipei', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(iso));
  } catch (err) { return ''; }
};

async function followOrder() {
  setResult('pending', '正在確認付款…');
  for (let i = 0; i < POLL_MAX; i++) {
    let order;
    try {
      order = await acct.getSponsorOrder(orderNo);
    } catch (err) {
      if (err.code === 'act014') { setResult('failed', '找不到這筆贊助，請用付款時的帳號登入。'); return; }
      if (err.code === 'act011' || err.status === 401) return;
      setResult('pending', '付款結果還在確認，可以稍後再回來看看。');
      return;
    }
    if (order.status === 'PAID') {
      setResult('paid', '已收到贊助，謝謝你。' + (LINES[order.planId] || ''));
      // New access token: the frame (and the games) see the new tier right away.
      try { await acct.refresh(); } catch (err) { /* the next renewal picks it up */ }
      const s = acct.getState();
      renderMe(s.account ? { ...s.account, sponsorTier: Math.max(s.account.sponsorTier, order.sponsorTier) } : null);
      return;
    }
    if (order.status === 'FAILED') { setResult('failed', '付款沒有完成，這次沒有扣款。'); return; }
    if (order.status === 'EXPIRED') { setResult('failed', '這筆付款已逾期。'); return; }
    if (order.status === 'AWAITING_PAYMENT') {
      const at = order.paymentExpireAt ? fmtDate(order.paymentExpireAt) : '';
      setResult('pending', at ? '已取得繳費帳號，請在 ' + at + ' 前完成轉帳，入帳後名框會自動掛上。'
        : '已取得繳費帳號，請依綠界頁面的期限完成轉帳。');
      return;
    }
    await sleep(POLL_MS);
  }
  setResult('pending', '付款結果還在確認，確認後名框會自動掛上；可以稍後再回來看看。');
}

async function start() {
  const state = await acct.init();
  lastLoggedIn = state.loggedIn;
  let status;
  try {
    status = await acct.getSponsorStatus();
  } catch (err) {
    show(['loading']);
    panels.loading.textContent = '連線出了點問題，請稍後再試。';
    return;
  }
  if (!state.loggedIn) {
    show(status.enabled ? ['signedOut'] : ['off']);
    if (orderNo) setResult('pending', '請先登入，才能查看這筆贊助的結果。');
    return;
  }
  renderMe(state.account);
  mode = status.enabled ? status.mode : null;
  if (!status.enabled) {
    show(['me', 'off']);
  } else if (status.mode === 'DONATE') {
    donateUrl = status.donateUrl;
    renderDonate(state.account);
    show(['me', 'donate']);
  } else {
    renderPlans(status.plans);
    show(['me', 'plans']);
  }
  if (orderNo && !followed) {
    followed = true;
    followOrder();
  }
}

// Sign-in / sign-out in the header (or another tab) re-renders the page; token renewals only refresh the preview.
let followed = false;
let lastLoggedIn = null;
acct.onChange((s) => {
  if (s.loggedIn !== lastLoggedIn) { lastLoggedIn = s.loggedIn; start(); return; }
  if (s.loggedIn) {
    renderMe(s.account);
    if (mode === 'DONATE') renderDonate(s.account);
  }
});
root.dataset.ready = 'true';
start();
