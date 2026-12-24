import { W } from './constants.js';

// Rows that must stay visible: top of the belt crowd down to the last parked car.
const TOP = 32;
const BOTTOM = 1156;
const SPARE_BELOW = 40; // spare height given to the lot before the plaza grows upwards

// Full bleed, like ver.S: the canvas always covers the whole box. The playfield is as large as fits and the
// scenery continues past it, so no screen shape leaves bars. All results are logical px except `scale`.
export function fitView(cw, ch, padTop = 0, padBottom = 0) {
  const scale = Math.min(cw / W, (ch - padTop - padBottom) / (BOTTOM - TOP));
  const w = cw / scale;
  const h = ch / scale;
  const spare = h - (padTop + padBottom) / scale - (BOTTOM - TOP);
  const bottom = BOTTOM + Math.min(SPARE_BELOW, spare / 2) + padBottom / scale;
  return { scale, w, h, x0: (W - w) / 2, y0: bottom - h };
}
