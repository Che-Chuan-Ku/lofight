/* Mobile drawer behaviour shared by every page with the site chrome (no libraries).
   Real button with aria-expanded; closes on link click, Esc (focus back to the button) and when the viewport grows
   to the desktop layout; locks background scroll and marks the content behind it inert while open.
   Classic script: build scripts inline it into static pages; the game bundle imports it for its side effect. */
(function () {
  var root = document.documentElement;
  var btn = document.querySelector('.sc-menu-btn');
  var drawer = document.getElementById('site-drawer');
  if (!btn || !drawer || btn.hasAttribute('data-sc-bound')) return;
  btn.setAttribute('data-sc-bound', '');
  var desktop = window.matchMedia('(min-width: 768px)');
  var header = document.querySelector('.sc-header');

  function behind() {
    return document.querySelectorAll('main, .sc-footer, .home-intro');
  }
  function setOpen(open, restoreFocus) {
    // A static header may be scrolled away (game page): bring it back before showing the drawer under it.
    if (open && window.scrollY > 0 && header && getComputedStyle(header).position !== 'sticky') window.scrollTo(0, 0);
    btn.setAttribute('aria-expanded', open ? 'true' : 'false');
    btn.setAttribute('aria-label', open ? '關閉選單' : '開啟選單');
    drawer.classList.toggle('is-open', open);
    root.classList.toggle('sc-nav-open', open);
    behind().forEach(function (el) { if (open) el.setAttribute('inert', ''); else el.removeAttribute('inert'); });
    if (!open && restoreFocus) btn.focus();
  }

  btn.addEventListener('click', function () { setOpen(btn.getAttribute('aria-expanded') !== 'true', false); });
  drawer.addEventListener('click', function (e) { if (e.target.closest('a')) setOpen(false, false); });
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape' && btn.getAttribute('aria-expanded') === 'true') setOpen(false, true);
  });
  var onWide = function (e) { if (e.matches) setOpen(false, false); };
  if (desktop.addEventListener) desktop.addEventListener('change', onWide); else desktop.addListener(onWide);
})();
