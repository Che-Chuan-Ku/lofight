// Operation registry: one entry per specs/api.yml operation (method, path, auth, params, request/response schemas).
// The API functions, the MSW handlers and tests/contract/check-api-contract.mjs all read this table,
// so a drift from api.yml shows up in one place. Sign-in belongs to the platform account service (SSO phase 2):
// this table has no session / login / nickname operation any more.
import * as T from '../types/index.js';

export const OPERATIONS = {
  getMyProgress: { method: 'GET', path: '/players/me', auth: 'required', response: T.PlayerDetailResponseSchema, errorCodes: [] },
  getMyWallet: { method: 'GET', path: '/players/me/wallet', auth: 'required', query: ['game'], response: T.WalletDetailResponseSchema, errorCodes: ['400012'] },
  listMyCoinLedgerEntries: { method: 'GET', path: '/players/me/coin-ledger-entries', auth: 'required', query: ['game', 'page'], response: T.CoinLedgerPageDataSchema, errorCodes: ['400007', '400009', '400012'] },
  claimAdReward: { method: 'POST', path: '/players/me/ad-rewards', auth: 'required', response: T.AdRewardDetailResponseSchema, successStatus: 201, errorCodes: ['eco001', 'eco002', 'eco003'] },
  listMyBuffInventories: { method: 'GET', path: '/players/me/buff-inventories', auth: 'required', response: T.BuffInventoryItemsDataSchema, errorCodes: [] },
  listShopItems: { method: 'GET', path: '/shop-items', auth: 'optional', response: T.ShopItemsDataSchema, errorCodes: [] },
  purchaseShopItem: { method: 'POST', path: '/shop-items/{shopItemId}/actions/purchase', auth: 'required', pathParams: ['shopItemId'], response: T.BuffPurchaseDetailResponseSchema, errorCodes: ['404001', 'shp001', 'shp002'] },
  createRun: { method: 'POST', path: '/runs', auth: 'required', request: T.RunCreateRequestSchema, response: T.RunDetailResponseSchema, successStatus: 201, errorCodes: ['400001', '400007', '400012', '400013', 'gam001', 'gam002'] },
  settleRun: { method: 'POST', path: '/runs/{runId}/actions/settle', auth: 'required', pathParams: ['runId'], request: T.RunSettleRequestSchema, response: T.RunSettlementDetailResponseSchema, errorCodes: ['400001', '400012', '403002', '404001', 'gam003', 'gam004'] },
  getLeaderboard: { method: 'GET', path: '/leaderboards', auth: 'optional', query: ['game', 'tier', 'boardVersion'], response: T.LeaderboardDetailResponseSchema, errorCodes: ['400001', '400012'] },
  // 400009 is not listed in api.yml x-error-codes but EventStatisticsService throws it; the client and mock handle it.
  getEventStatistics: { method: 'GET', path: '/internal/ops/event-statistics', auth: 'none', query: ['from', 'to'], response: T.EventStatisticsDetailResponseSchema, errorCodes: ['400001', '400007', '400009'] }
};

// Deferred in api.yml (x-deferred: true): contract kept, no client function or handler this round. None since SSO phase 2.
export const DEFERRED_OPERATIONS = [];
