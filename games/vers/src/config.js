export const APP_VERSION = __APP_VERSION__;
export const NAME_MAX = 12;

// CHANGE 2026-11-17 (D43): the sponsor card temporarily takes the rewarded-ad card's place.
// Flip to true to bring the ad card back; AdRewardCard and lib/ads.js are kept as they are.
export const AD_REWARD_CARD_ENABLED = false;

// CHANGE 2026-12-15: sponsorship moved to the platform (account service page at the site root).
export const SPONSOR_URL = '/sponsor.html';

// D36: creator's Linktree (home top-right mark, privacy page contact)
export const LINKTREE_URL = 'https://linktr.ee/chechuan.ku';
