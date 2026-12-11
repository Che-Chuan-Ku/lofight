package com.crowdsiege.api.steps.account.aggregate_given;

import com.crowdsiege.api.cucumber.MutableClock;
import com.crowdsiege.api.model.Player;
import com.crowdsiege.api.model.PlayerKind;
import com.crowdsiege.api.model.Wallet;
import com.crowdsiege.api.repository.PlayerRepository;
import com.crowdsiege.api.repository.WalletRepository;
import com.crowdsiege.api.steps.helpers.ScenarioContextHelper;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

public class PlayerGivenSteps {

    @Autowired
    private PlayerRepository playerRepository;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private ScenarioContextHelper contextHelper;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Given("系統中有以下玩家：")
    public void 系統中有以下玩家(DataTable dataTable) {
        Instant now = clock.instant();
        for (Map<String, String> row : dataTable.asMaps()) {
            Long playerId = playerRepository.nextId();
            String kind = row.get("playerKind");
            Player player = new Player(playerId, kind == null ? PlayerKind.MEMBER : PlayerKind.valueOf(kind),
                    row.get("nickname"), null, now);
            if (Boolean.parseBoolean(row.get("isSilverUnlocked"))) {
                player.unlockSilver(now);
            }
            playerRepository.save(player);
            walletRepository.save(new Wallet(playerId, 0, now));
            // SSO phase 2: every player is bound to a platform account; voided rows stand for legacy data only.
            UUID accountId = UUID.randomUUID();
            jdbc.update("UPDATE players SET account_id = ?, is_voided = ? WHERE id = ?", accountId,
                    Boolean.parseBoolean(row.get("isVoided")), playerId);
            contextHelper.putPlayerId(row.get("玩家"), playerId);
            contextHelper.putAccountId(row.get("玩家"), accountId);
        }
    }
}
