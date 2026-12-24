package com.crowdsiege.api.dto.response;

import com.crowdsiege.api.model.Game;
import com.crowdsiege.api.model.RunState;
import java.util.List;

public record RunSettlementDetailResponse(
        Game game,
        String runId,
        RunState runState,
        int coinsAwarded,
        int walletCoins,
        boolean isSilverNewlyUnlocked,
        List<BossRewardResponse> bossRewards) {
}
