package com.crowdsiege.api.dto.response;

import java.util.List;

/**
 * listShopItems data: buff items plus the rewarded ad option state (AMB-A6=a). Sponsorship moved to the platform
 * (CHANGE 2026-12-15): the shop card links out and needs nothing from this response.
 */
public record ShopItemsResponse(List<ShopItemListResponse> items, AdRewardStatusResponse adReward) {
}
