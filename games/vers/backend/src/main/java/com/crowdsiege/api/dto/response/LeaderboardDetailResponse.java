package com.crowdsiege.api.dto.response;

import com.crowdsiege.api.model.Game;
import com.crowdsiege.api.model.Tier;
import java.util.List;

public record LeaderboardDetailResponse(
        Game game,
        String boardVersion,
        Tier tier,
        List<LeaderboardEntryListResponse> entries,
        LeaderboardEntryListResponse myRank,
        List<LeaderboardEntryListResponse> neighbors) {
}
