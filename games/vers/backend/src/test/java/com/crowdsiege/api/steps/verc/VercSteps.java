package com.crowdsiege.api.steps.verc;

import static org.assertj.core.api.Assertions.assertThat;

import com.crowdsiege.api.cucumber.JwtHelper;
import com.crowdsiege.api.cucumber.MutableClock;
import com.crowdsiege.api.cucumber.ScenarioContext;
import com.crowdsiege.api.steps.helpers.ApiClient;
import com.crowdsiege.api.steps.helpers.CellValues;
import com.crowdsiege.api.steps.helpers.RequestBodies;
import com.crowdsiege.api.steps.helpers.ResponseReader;
import com.crowdsiege.api.steps.helpers.ScenarioContextHelper;
import com.fasterxml.jackson.databind.JsonNode;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

/**
 * DAYWAR ver.C on the shared backend. Everything goes through the HTTP API, as the game does.
 */
public class VercSteps {

    private static final int RUN_MINUTES = 60;

    @Autowired
    private ApiClient apiClient;

    @Autowired
    private ScenarioContext scenarioContext;

    @Autowired
    private ScenarioContextHelper contextHelper;

    @Autowired
    private ResponseReader responseReader;

    @Autowired
    private JwtHelper jwtHelper;

    @Autowired
    private MutableClock clock;

    @When("以 game {string}、tier {string} 開局")
    public void 開局(String game, String tier) {
        scenarioContext.setLastResponse(apiClient.post("/runs",
                RequestBodies.of("game", game, "tier", tier), scenarioContext.getAccessToken()));
    }

    /** Starts a ver.C run, lets the server clock pass, and settles it. */
    @When("玩家 {string} 完成一局 ver.C：")
    @Given("玩家 {string} 已完成一局 ver.C：")
    public void 完成一局(String playerName, DataTable dataTable) {
        String token = jwtHelper.generateToken(contextHelper.getPlayerId(playerName));
        ResponseEntity<String> created = apiClient.post("/runs",
                RequestBodies.of("game", "VERC", "tier", "BRONZE"), token);
        assertThat(created.getStatusCode().is2xxSuccessful()).as("開局 %s", created.getBody()).isTrue();
        String runId = responseReader.parse(created).path("data").path("runId").asText();
        clock.setInstant(clock.instant().plus(Duration.ofMinutes(RUN_MINUTES)));
        // The hour may outlive the access token: carry on with a fresh one.
        token = jwtHelper.generateToken(contextHelper.getPlayerId(playerName));
        scenarioContext.setAccessToken(token);
        Map<String, String> row = dataTable.asMaps().get(0);
        List<Map<String, Object>> clears = new ArrayList<>();
        for (String clear : CellValues.csv(row.get("clears"))) {
            String[] parts = clear.split("@");
            clears.add(Map.of("bossSeq", Integer.valueOf(parts[0]), "killedAtSecond", Integer.valueOf(parts[1])));
        }
        scenarioContext.setLastResponse(apiClient.post("/runs/" + runId + "/actions/settle", RequestBodies.of(
                "gameSeconds", CellValues.integerOrNull(row.get("gameSeconds")),
                "isVictory", Boolean.valueOf(row.get("isVictory")),
                "bossKills", clears,
                "deathCause", row.get("deathCause")), token));
    }

    @Then("回應的 game 應為 {string}")
    public void 回應的game應為(String game) {
        assertThat(responseReader.data().path("game").asText()).isEqualTo(game);
    }

    @Then("回應的 boardVersion 應為 {string}")
    public void 回應的boardVersion應為(String boardVersion) {
        assertThat(responseReader.data().path("boardVersion").asText()).isEqualTo(boardVersion);
    }

    @Then("回應的 bronzeBestBossesKilled 應為 {int}")
    public void 回應的最佳擊破數應為(int count) {
        assertThat(responseReader.data().path("bronzeBestBossesKilled").asInt(-1)).isEqualTo(count);
    }

    @Then("本局入帳應為 {int}，ver.C 餘額應為 {int}，未解鎖 silver")
    public void 本局入帳(int coins, int balance) {
        JsonNode data = responseReader.data();
        assertThat(data.path("coinsAwarded").asInt()).isEqualTo(coins);
        assertThat(data.path("walletCoins").asInt()).isEqualTo(balance);
        assertThat(data.path("isSilverNewlyUnlocked").asBoolean()).isFalse();
    }

    @Then("玩家 {string} 的錢包查詢應為：")
    public void 錢包查詢(String playerName, DataTable dataTable) {
        String token = jwtHelper.generateToken(contextHelper.getPlayerId(playerName));
        for (Map<String, String> row : dataTable.asMaps()) {
            String query = row.get("game") == null ? "" : "?game=" + row.get("game");
            JsonNode wallet = responseReader.parse(apiClient.get("/players/me/wallet" + query, token)).path("data");
            assertThat(wallet.path("coins").asInt()).as("錢包 %s", row).isEqualTo(Integer.parseInt(row.get("coins")));
            JsonNode ledger = responseReader
                    .parse(apiClient.get("/players/me/coin-ledger-entries" + query, token)).path("data");
            assertThat(ledger.path("totalCount").asInt()).as("帳本筆數 %s", row)
                    .isEqualTo(Integer.parseInt(row.get("ledgerCount")));
        }
    }

    @Then("game {string} 的 BRONZE 榜應依序為：")
    public void 榜應依序為(String game, DataTable dataTable) {
        JsonNode entries = responseReader.parse(apiClient.get("/leaderboards?tier=BRONZE&game=" + game,
                null)).path("data").path("entries");
        List<List<String>> actual = new ArrayList<>();
        entries.forEach(entry -> actual.add(List.of(entry.path("nickname").asText(),
                entry.path("gameSeconds").asText(), entry.path("bossesKilled").asText())));
        List<List<String>> expected = dataTable.asMaps().stream()
                .map(row -> List.of(row.get("nickname"), row.get("gameSeconds"), row.get("bossesKilled"))).toList();
        assertThat(actual).isEqualTo(expected);
    }

    @Then("game {string} 的 BRONZE 榜應為空")
    public void 榜應為空(String game) {
        JsonNode entries = responseReader.parse(apiClient.get("/leaderboards?tier=BRONZE&game=" + game,
                null)).path("data").path("entries");
        assertThat(entries.isArray() && entries.isEmpty()).as("榜 %s", entries).isTrue();
    }
}
