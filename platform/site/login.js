// Login / register page (/login.html). ?next=<path> returns there after signing in; only same-origin site paths
// are honoured (leading "/", not "//" or "/\"), anything else goes to "/".
import * as acct from './account-client.js';

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function safeNext(raw) {
  if (typeof raw !== 'string' || raw === '') return '/';
  // Control characters and whitespace are stripped by URL parsing ("/\t/evil" -> "//evil"): refuse them outright.
  if (!/^\/(?![/\\])/.test(raw) || /[\u0000- \u007f\\]/.test(raw)) return '/';
  let url;
  try { url = new URL(raw, location.origin); } catch (err) { return '/'; }
  if (url.origin !== location.origin || url.pathname === '/login.html') return '/';
  return url.pathname + url.search + url.hash;
}

const params = new URLSearchParams(location.search);
const next = safeNext(params.get('next'));
const go = () => location.replace(next);

const panel = document.querySelector('.pf-auth-panel');
const form = document.getElementById('auth-form');
const email = document.getElementById('f-email');
const pwLogin = document.getElementById('f-pw');
const pwNew = document.getElementById('f-pw-new');
const consent = document.getElementById('f-consent');
const formError = document.getElementById('f-form-err');
const submit = document.getElementById('f-submit');
const modeInputs = document.querySelectorAll('input[name="authmode"]');

const mode = () => panel.dataset.mode;
function setMode(m) {
  panel.dataset.mode = m;
  modeInputs.forEach((r) => { r.checked = r.value === m; });
  submit.textContent = m === 'register' ? '註冊' : '登入';
  clearErrors();
}
modeInputs.forEach((r) => r.addEventListener('change', () => { if (r.checked) setMode(r.value); }));
setMode(params.get('mode') === 'register' ? 'register' : 'login');

function fieldError(input, msg) {
  const el = document.getElementById(input.id + '-err');
  if (el) el.textContent = msg || '';
  input.setAttribute('aria-invalid', msg ? 'true' : 'false');
}
function clearErrors() {
  [email, pwLogin, pwNew, consent].forEach((i) => fieldError(i, ''));
  formError.textContent = '';
}

function setBusy(busy) {
  submit.classList.toggle('is-loading', busy);
  if (busy) submit.setAttribute('aria-busy', 'true'); else submit.removeAttribute('aria-busy');
  submit.textContent = busy ? (mode() === 'register' ? '註冊中…' : '登入中…') : (mode() === 'register' ? '註冊' : '登入');
}

form.addEventListener('submit', async (e) => {
  e.preventDefault();
  clearErrors();
  const register = mode() === 'register';
  const address = email.value.trim();
  const pwInput = register ? pwNew : pwLogin;
  const password = pwInput.value;
  let first = null;
  if (!EMAIL.test(address)) { fieldError(email, 'Email 格式不正確，請檢查後再試。'); first = first || email; }
  if (register) {
    const n = Array.from(password).length;
    if (n < 8 || n > 72) { fieldError(pwInput, n < 8 ? '密碼至少需要 8 個字元。' : '密碼最多 72 個字元。'); first = first || pwInput; }
    if (!consent.checked) { fieldError(consent, '請先勾選同意服務條款與隱私權政策。'); first = first || consent; }
  } else if (!password) {
    fieldError(pwInput, '請輸入密碼。');
    first = first || pwInput;
  }
  if (first) { first.focus(); return; }

  setBusy(true);
  try {
    if (register) await acct.register(address, password);
    else await acct.loginWithPassword(address, password);
    go();
  } catch (err) {
    const msg = acct.describeError(err);
    if (err.code === 'act001' || err.code === 'act004') { fieldError(email, msg); email.focus(); }
    else if (err.code === 'act002') { fieldError(pwInput, msg); pwInput.focus(); }
    else { formError.textContent = msg; }
  } finally {
    setBusy(false);
  }
});

// Google: shown only when the page was rendered with a client id (platform/docker-entrypoint.sh).
function googleClientId() {
  const meta = document.querySelector('meta[name="google-client-id"]');
  const id = meta ? meta.getAttribute('content') || '' : '';
  return /^[A-Za-z0-9._-]+$/.test(id) && !id.startsWith('__') ? id : '';
}
function loadGis() {
  return new Promise((resolve, reject) => {
    if (window.google && window.google.accounts && window.google.accounts.id) { resolve(); return; }
    const s = document.createElement('script');
    s.src = 'https://accounts.google.com/gsi/client';
    s.async = true;
    s.onload = () => resolve();
    s.onerror = () => reject(new Error('gsi'));
    document.head.appendChild(s);
  });
}
async function setUpGoogle() {
  const clientId = googleClientId();
  const box = document.querySelector('[data-google]');
  if (!clientId || !box) return;
  try { await loadGis(); } catch (err) { return; }
  box.hidden = false;
  const target = document.getElementById('g-btn');
  window.google.accounts.id.initialize({
    client_id: clientId,
    ux_mode: 'popup',
    auto_select: false,
    callback: async (r) => {
      if (!r || !r.credential) return;
      formError.textContent = '';
      try {
        await acct.loginWithGoogle(r.credential);
        go();
      } catch (err) {
        formError.textContent = acct.describeError(err);
      }
    }
  });
  window.google.accounts.id.renderButton(target, {
    type: 'standard', theme: 'outline', size: 'large', text: 'continue_with', shape: 'rectangular',
    locale: 'zh-TW', width: Math.min(400, Math.max(200, Math.round(target.clientWidth || 300)))
  });
}

// Already signed in: nothing to do here.
acct.init().then((s) => { if (s.loggedIn) go(); else setUpGoogle(); });
