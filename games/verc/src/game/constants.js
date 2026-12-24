// All tunable numbers live here. Logical canvas size; the renderer scales it to the screen.
export const W = 600;
export const H = 1180;

export const COLORS = {
  red: '#f0283c', blue: '#1583f5', green: '#35cf2b', yellow: '#fdbb12',
  pink: '#f33fb4', orange: '#fb7a1c', purple: '#9a45ec', cyan: '#1fd2e6',
  brown: '#7d2f0c',
};
export const COLOR_KEYS = Object.keys(COLORS);

// len / wid are the footprint in the lot, cap is how many passengers fit.
export const SIZES = {
  S: { len: 48, wid: 27, cap: 16 },
  M: { len: 61, wid: 28, cap: 24 },
  L: { len: 75, wid: 29, cap: 40 },
};

export const LANES = 4;           // passengers per row
export const ROW_GAP = 15.5;      // belt distance between rows
export const LANE_GAP = 16;       // distance between passengers in a row
export const BELT_SPEED = 78;     // px per second
export const BELT_WIDTH = 78;

export const SLOT_COUNT = 6;
export const SLOT_BONUS = 1;      // extra slots granted by the one-time rescue
export const SLOT_Y = 432;
export const SLOT_ANGLE = -0.22;  // parked cars lean a little
export const ROAD_Y = 503;        // lane used to enter and leave the slots
export const EXIT_Y = 556;        // lane between the road and the lot

export const LOT = { x0: 34, y0: 582, x1: 566, y1: 1150 };

export const GATE_HALF = 50;      // half length of the opening at the bottom of the belt
export const BOARD_RATE = 26;     // passengers per second, per car
export const HOP_TIME = 0.42;
export const CAR_SPEED = 620;
export const FAIL_GRACE = 1.6;    // seconds the deadlock must hold before the level fails
