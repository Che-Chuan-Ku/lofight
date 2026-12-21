// Platform header account slot: "登入" ghost button when signed out, nickname chip (menu: 修改暱稱 / 登出) when signed in.
// The static HTML carries the sponsor link and the login link (both work without JS); the chip (appended after them,
// so the sponsor link sits right beside it) and the nickname dialog are built here.
import * as acct from './account-client.js';

const slot = document.querySelector('[data-acct]');
if (slot) {
  const login = slot.querySelector('[data-acct-login]');
  // Come back to this page after signing in.
  const here = location.pathname + location.search + location.hash;
  if (login && here !== '/') login.href = '/login.html?next=' + encodeURIComponent(here);

  const wrap = document.createElement('div');
  wrap.className = 'pf-acct__wrap';
  wrap.hidden = true;
  wrap.innerHTML = '<button type="button" class="pf-chip" aria-haspopup="menu" aria-expanded="false" aria-controls="pf-acct-menu">'
    + '<span class="pf-avatar" aria-hidden="true"></span><span class="pf-chip__name"></span></button>'
    + '<div class="pf-menu" id="pf-acct-menu" role="menu" aria-label="帳號" hidden>'
    + '<button type="button" role="menuitem" data-act="nickname">修改暱稱</button>'
    + '<button type="button" role="menuitem" data-act="logout">登出</button></div>';
  slot.appendChild(wrap);
  const chip = wrap.querySelector('.pf-chip');
  const menu = wrap.querySelector('.pf-menu');

  const setMenu = (open, focusChip) => {
    menu.hidden = !open;
    chip.setAttribute('aria-expanded', open ? 'true' : 'false');
    if (open) menu.querySelector('button').focus();
    else if (focusChip) chip.focus();
  };
  chip.addEventListener('click', () => setMenu(menu.hidden, false));
  document.addEventListener('click', (e) => { if (!menu.hidden && !wrap.contains(e.target)) setMenu(false, false); });
  wrap.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && !menu.hidden) { setMenu(false, true); return; }
    if (menu.hidden || (e.key !== 'ArrowDown' && e.key !== 'ArrowUp')) return;
    const items = [...menu.querySelectorAll('button')];
    const i = items.indexOf(document.activeElement);
    items[(i + (e.key === 'ArrowDown' ? 1 : items.length - 1)) % items.length].focus();
    e.preventDefault();
  });
  menu.addEventListener('click', async (e) => {
    const act = e.target.closest('[data-act]');
    if (!act) return;
    setMenu(false, false);
    if (act.dataset.act === 'logout') {
      try { await acct.logout(); } catch (err) { /* signed out locally either way */ }
      if (login) login.focus();
    } else {
      openNicknameDialog(chip);
    }
  });

  const render = (state) => {
    const signedIn = !!(state && state.loggedIn);
    if (login) login.hidden = signedIn;
    wrap.hidden = !signedIn;
    if (signedIn) {
      const name = state.account.nickname || '';
      chip.querySelector('.pf-chip__name').textContent = name;
      chip.querySelector('.pf-avatar').textContent = Array.from(name)[0] || '';
      chip.setAttribute('aria-label', '帳號：' + name);
    } else {
      setMenu(false, false);
    }
  };
  acct.onChange(render);
  acct.init().then(render);
}

let dialog = null;
function openNicknameDialog(returnFocus) {
  if (!dialog) {
    dialog = document.createElement('dialog');
    dialog.className = 'pf-dialog';
    dialog.setAttribute('aria-labelledby', 'pf-nick-title');
    dialog.innerHTML = '<form novalidate><h2 id="pf-nick-title">修改暱稱</h2>'
      + '<div class="pf-field"><label for="pf-nick">暱稱</label>'
      + '<input id="pf-nick" name="nickname" type="text" autocomplete="nickname" aria-describedby="pf-nick-err pf-nick-help">'
      + '<p class="field-error" id="pf-nick-err" role="alert"></p>'
      + '<p class="pf-hint" id="pf-nick-help">1 到 12 個字，會顯示給其他玩家。</p></div>'
      + '<div class="pf-dialog__actions"><button type="button" class="sc-btn sc-btn--ghost" data-cancel>取消</button>'
      + '<button type="submit" class="sc-btn sc-btn--primary">儲存</button></div></form>';
    document.body.appendChild(dialog);
    const form = dialog.querySelector('form');
    const input = dialog.querySelector('input');
    const error = dialog.querySelector('.field-error');
    const save = dialog.querySelector('[type="submit"]');
    const showError = (msg) => {
      error.textContent = msg;
      input.setAttribute('aria-invalid', msg ? 'true' : 'false');
    };
    dialog.querySelector('[data-cancel]').addEventListener('click', () => dialog.close());
    input.addEventListener('input', () => { if (error.textContent) showError(''); });
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      const value = input.value.trim();
      const length = Array.from(value).length;
      if (length < 1 || length > 12) { showError('暱稱需為 1 到 12 個字。'); input.focus(); return; }
      showError('');
      save.classList.add('is-loading');
      save.setAttribute('aria-busy', 'true');
      try {
        await acct.updateNickname(value);
        dialog.close();
      } catch (err) {
        showError(acct.describeError(err));
      } finally {
        save.classList.remove('is-loading');
        save.removeAttribute('aria-busy');
      }
    });
    dialog.addEventListener('close', () => { if (dialog.returnFocusTo) dialog.returnFocusTo.focus(); });
  }
  const state = acct.getState();
  const input = dialog.querySelector('input');
  input.value = state.account ? state.account.nickname : '';
  dialog.querySelector('.field-error').textContent = '';
  input.setAttribute('aria-invalid', 'false');
  dialog.returnFocusTo = returnFocus;
  dialog.showModal();
  input.select();
}
