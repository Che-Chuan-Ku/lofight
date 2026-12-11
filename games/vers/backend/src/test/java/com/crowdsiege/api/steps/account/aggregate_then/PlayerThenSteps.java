package com.crowdsiege.api.steps.account.aggregate_then;

import static org.assertj.core.api.Assertions.assertThat;

import com.crowdsiege.api.repository.PlayerRepository;
import com.crowdsiege.api.steps.helpers.PlayerStateAssertions;
import com.crowdsiege.api.steps.helpers.ScenarioContextHelper;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Then;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

public class PlayerThenSteps {

    @Autowired
    private PlayerRepository playerRepository;

    @Autowired
    private PlayerStateAssertions playerStateAssertions;

    @Autowired
    private ScenarioContextHelper contextHelper;

    @Autowired
    private JdbcTemplate jdbc;

    @Then("玩家 {string} 應為：")
    public void 玩家應為(String playerName, DataTable dataTable) {
        playerStateAssertions.assertPlayer(contextHelper.getPlayerId(playerName), dataTable.asMaps().get(0));
    }

    @Then("平台帳號 {string} 對應的玩家數應為 {int}")
    public void 平台帳號對應的玩家數應為(String accountLabel, int count) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM players WHERE account_id = ?", Integer.class,
                contextHelper.getAccountId(accountLabel))).as("平台帳號 %s 玩家數", accountLabel).isEqualTo(count);
    }

    @Then("平台帳號 {string} 對應玩家的金幣餘額應為 {int}")
    public void 平台帳號對應玩家的金幣餘額應為(String accountLabel, int coins) {
        assertThat(jdbc.queryForObject("SELECT w.coins FROM wallets w JOIN players p ON p.id = w.player_id "
                + "WHERE p.account_id = ?", Integer.class, contextHelper.getAccountId(accountLabel)))
                .as("平台帳號 %s 金幣", accountLabel).isEqualTo(coins);
    }

    @Then("平台帳號 {string} 對應玩家的錢包數應為 {int}")
    public void 平台帳號對應玩家的錢包數應為(String accountLabel, int count) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM wallets w JOIN players p ON p.id = w.player_id "
                + "WHERE p.account_id = ?", Integer.class, contextHelper.getAccountId(accountLabel)))
                .as("平台帳號 %s 錢包數", accountLabel).isEqualTo(count);
    }

    @Then("系統中玩家總數應為 {int}")
    public void 系統中玩家總數應為(int count) {
        assertThat(playerRepository.count()).as("玩家總數").isEqualTo(count);
    }
}
