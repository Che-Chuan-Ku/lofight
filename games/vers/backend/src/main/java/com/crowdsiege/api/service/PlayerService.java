package com.crowdsiege.api.service;

import com.crowdsiege.api.common.exception.BusinessException;
import com.crowdsiege.api.common.exception.CommonErrorCode;
import com.crowdsiege.api.config.GameProperties;
import com.crowdsiege.api.dto.response.PlayerDetailResponse;
import com.crowdsiege.api.model.Game;
import com.crowdsiege.api.model.Player;
import com.crowdsiege.api.model.RunState;
import com.crowdsiege.api.model.Tier;
import com.crowdsiege.api.repository.PlayerRepository;
import com.crowdsiege.api.repository.RunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Player progress (silver unlock state). The nickname is the platform nickname snapshot (PlayerAccountService).
 */
@Service
public class PlayerService {

    private final PlayerRepository playerRepository;
    private final RunRepository runRepository;
    private final GameProperties gameProperties;

    public PlayerService(PlayerRepository playerRepository, RunRepository runRepository,
                         GameProperties gameProperties) {
        this.playerRepository = playerRepository;
        this.runRepository = runRepository;
        this.gameProperties = gameProperties;
    }

    @Transactional(readOnly = true)
    public PlayerDetailResponse getProgress(Long playerId) {
        return toResponse(getPlayer(playerId));
    }

    public Player getPlayer(Long playerId) {
        return playerRepository.findById(playerId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.TOKEN_INVALID));
    }

    /**
     * Unlock hint shown while silver is locked (ASM-07): best bronze bosses killed over settled runs only.
     */
    public SilverUnlockHint silverUnlockHint(Player player) {
        if (player.isSilverUnlocked()) {
            return SilverUnlockHint.NONE;
        }
        int bestBossesKilled = runRepository.findBestBossesKilled(player.getId(), Game.VERS, Tier.BRONZE,
                RunState.SETTLED)
                .orElse(0);
        return new SilverUnlockHint(gameProperties.getSilverUnlockBossSeq(), bestBossesKilled);
    }

    private PlayerDetailResponse toResponse(Player player) {
        SilverUnlockHint hint = silverUnlockHint(player);
        return new PlayerDetailResponse(String.valueOf(player.getId()), player.getNickname(),
                player.getPlayerKind(), player.isSilverUnlocked(), hint.silverUnlockBossSeq(),
                hint.bronzeBestBossesKilled());
    }

    public record SilverUnlockHint(Integer silverUnlockBossSeq, Integer bronzeBestBossesKilled) {

        static final SilverUnlockHint NONE = new SilverUnlockHint(null, null);

        /** Signed-out visitor: silver locked, nothing cleared yet. */
        public static SilverUnlockHint signedOut(int silverUnlockBossSeq) {
            return new SilverUnlockHint(silverUnlockBossSeq, 0);
        }
    }
}
