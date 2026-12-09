// Site chrome behaviour on the game page (/vers/).
// 1. Mobile drawer: the shared script in shared/site-chrome/drawer.js (same file the static pages inline).
// 2. Exit to all games on in-game menu screens: the game marks menu screens with #stage[data-menu] (App.jsx) and runs
//    with body.in-run; during a battle (#stage without data-menu) the exit is never shown. On tablet / desktop it sits
//    just outside the canvas' top-left corner; when there is no room beside the canvas (phones) it stays hidden.
import '../../../shared/site-chrome/drawer.js';

const GAP = 8;
const SIZE = 44;   // .sc-exit is 44x44 (shared/site-chrome/chrome.css)

function bindGameExit() {
  const exit = document.querySelector('.sc-game-exit');
  if (!exit) return;
  const wide = window.matchMedia('(min-width: 768px)');
  let raf = 0;

  function place() {
    raf = 0;
    const stage = document.getElementById('stage');
    const menu = document.body.classList.contains('in-run') && stage && stage.hasAttribute('data-menu');
    let ok = false;
    if (menu && wide.matches) {
      const r = (document.getElementById('c') || stage).getBoundingClientRect();
      const left = r.left - SIZE - GAP;
      if (r.width > 0 && left >= GAP) {
        exit.style.left = Math.round(left) + 'px';
        exit.style.top = Math.round(Math.max(GAP, r.top)) + 'px';
        ok = true;
      }
    }
    exit.classList.toggle('is-placed', ok);
  }
  // Measure after the game has resized its canvas (its resize handler runs in the same task).
  const schedule = () => { if (!raf) raf = requestAnimationFrame(place); };

  window.addEventListener('resize', schedule);
  new MutationObserver(schedule).observe(document.body, { attributes: true, attributeFilter: ['class'] });
  const root = document.getElementById('root');
  // Only data-menu: the HUD rewrites text every frame, so childList / style observers would measure during battle.
  if (root) new MutationObserver(schedule).observe(root, { subtree: true, attributes: true, attributeFilter: ['data-menu'] });
  schedule();
}

export function initSiteChrome() {
  bindGameExit();
}
