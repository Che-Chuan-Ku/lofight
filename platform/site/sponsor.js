// Sponsor page (/sponsor.html): pick a plan -> form POST to ECPay -> ECPay sends the browser back here with
// ?order=<MerchantTradeNo> and the page shows that order's result. Signed-out visitors get a sign-in link that returns
// here. Sponsorship is bound to the platform account; the game frames follow the token claim sponsorTier.
import * as acct from './account-client.js';

// One line per plan id (account service sponsor.plans); an unknown id shows only its amount.
const LINES = {
  TWD_10: '請作者喝杯麥香，續命一個下午。',
  TWD_50: '1+1 自由配，作者今天不挨餓。',
  TWD_120: '雞腿大便當一個。吃飽了，才有力氣修 bug。',
  TWD_200: '你的 Token，會變成下一款遊戲。'
};
const ORDER = /^DW[0-9A-Z]{18}$/;
const POLL_MS = 3000;
const POLL_MAX = 10;

const $ = (sel) => document.querySelector(sel);
const root = $('[data-sp]');
const panels = {
  loading: $('[data-sp-loading]'),
  off: $('[data-sp-off]'),
  signedOut: $('[data-sp-signed-out]'),
  me: $('[data-sp-me]'),
  plans: $('[data-sp-plans]')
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
    formError.textContent = err instanceof acct.AccountError ? acct.describeError(err) : '系統忙碌中，請稍後再試。';
  }
});
// Coming back with the browser's back button from ECPay restores this page from the bfcache: reset the button.
window.addEventListener('pageshow', (e) => { if (e.persisted) setBusy(false); });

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
  if (!status.enabled) {
    show(['me', 'off']);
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
  if (s.loggedIn) renderMe(s.account);
});
root.dataset.ready = 'true';
start();
