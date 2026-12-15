package com.crowdsiege.api.steps.common.aggregate_given;

import com.crowdsiege.api.cucumber.JwtHelper;
import com.crowdsiege.api.cucumber.JwtHelper.TokenSubject;
import com.crowdsiege.api.cucumber.ScenarioContext;
import com.crowdsiege.api.steps.helpers.ApiClient;
import com.crowdsiege.api.steps.helpers.ScenarioContextHelper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cucumber.java.en.Given;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

/**
 * Caller identity: platform account access tokens signed with the test-only key (SSO phase 2).
 */
public class AccessTokenGivenSteps {

    /**
     * Memo key of the subject holding "a valid access token" (a TokenSubject, or a player id whose nickname snapshot
     * is read at issue time); the token is re-issued when the scenario moves the clock so it stays valid (see
     * ClockGivenSteps).
     */
    public static final String VALID_TOKEN_PLAYER_ID = "validTokenPlayerId";
    public static final String VALID_TOKEN_SUBJECT = "validTokenSubject";

    @Autowired
    private ScenarioContext scenarioContext;

    @Autowired
    private ScenarioContextHelper contextHelper;

    @Autowired
    private JwtHelper jwtHelper;

    @Autowired
    private ApiClient apiClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Given("目前以玩家 {string} 的有效存取權杖操作")
    public void 目前以玩家的有效存取權杖操作(String playerName) {
        Long playerId = contextHelper.getPlayerId(playerName);
        scenarioContext.setAccessToken(jwtHelper.generateToken(playerId));
        remember(playerId, null);
    }

    @Given("目前以玩家 {string} 的平台權杖操作，權杖暱稱為 {string}")
    public void 目前以玩家的平台權杖操作權杖暱稱為(String playerName, String nickname) {
        TokenSubject subject = new TokenSubject(contextHelper.getAccountId(playerName), nickname);
        scenarioContext.setAccessToken(jwtHelper.generateToken(subject));
        remember(null, subject);
    }

    @Given("目前以玩家 {string} 的平台權杖操作，權杖贊助等級為 {int}")
    public void 目前以玩家的平台權杖操作權杖贊助等級為(String playerName, int tier) {
        useSubject(jwtHelper.subjectOf(contextHelper.getPlayerId(playerName)).withSponsorTier(tier));
    }

    /** Raw JSON value of the sponsorTier claim, e.g. "\"2\"", 1.5, 5, -1, true (lenient reading → tier 0). */
    @Given("目前以玩家 {string} 的平台權杖操作，權杖 sponsorTier 宣告值為 {string}")
    public void 目前以玩家的平台權杖操作權杖sponsorTier宣告值為(String playerName, String rawJson) {
        useSubject(jwtHelper.subjectOf(contextHelper.getPlayerId(playerName)).withSponsorTier(parseJson(rawJson)));
    }

    @Given("目前以玩家 {string} 的平台權杖操作，權杖不含贊助等級")
    public void 目前以玩家的平台權杖操作權杖不含贊助等級(String playerName) {
        useSubject(jwtHelper.subjectOf(contextHelper.getPlayerId(playerName)));
    }

    /**
     * The player has called the API once with a platform token carrying the given tier (the snapshot is taken on any
     * authenticated call). Does not touch the scenario's current token or last response.
     */
    @Given("玩家 {string} 曾以權杖贊助等級 {int} 呼叫 API")
    public void 玩家曾以權杖贊助等級呼叫API(String playerName, int tier) {
        String token = jwtHelper.generateToken(
                jwtHelper.subjectOf(contextHelper.getPlayerId(playerName)).withSponsorTier(tier));
        ResponseEntity<String> response = apiClient.get("/players/me", token);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("setup call failed: " + response.getStatusCode() + " " + response.getBody());
        }
    }

    @Given("目前以新的平台帳號 {string} 操作，權杖暱稱為 {string}")
    public void 目前以新的平台帳號操作權杖暱稱為(String accountLabel, String nickname) {
        UUID accountId = UUID.randomUUID();
        contextHelper.putAccountId(accountLabel, accountId);
        TokenSubject subject = new TokenSubject(accountId, nickname);
        scenarioContext.setAccessToken(jwtHelper.generateToken(subject));
        remember(null, subject);
    }

    @Given("目前以玩家 {string} 已過期的存取權杖操作")
    public void 目前以玩家已過期的存取權杖操作(String playerName) {
        scenarioContext.setAccessToken(jwtHelper.generateExpiredToken(contextHelper.getPlayerId(playerName)));
        remember(null, null);
    }

    @Given("目前以玩家 {string} 的舊版塔防權杖操作")
    public void 目前以玩家的舊版塔防權杖操作(String playerName) {
        scenarioContext.setAccessToken(jwtHelper.generateLegacyGameToken(contextHelper.getPlayerId(playerName)));
        remember(null, null);
    }

    @Given("目前以玩家 {string} 不合格的平台權杖操作：{string}")
    public void 目前以玩家不合格的平台權杖操作(String playerName, String defect) {
        scenarioContext.setAccessToken(jwtHelper.generateDefectiveToken(contextHelper.getPlayerId(playerName), defect));
        remember(null, null);
    }

    @Given("目前未攜帶存取權杖")
    public void 目前未攜帶存取權杖() {
        scenarioContext.setAccessToken(null);
        remember(null, null);
    }

    private void useSubject(TokenSubject subject) {
        scenarioContext.setAccessToken(jwtHelper.generateToken(subject));
        remember(null, subject);
    }

    private Object parseJson(String rawJson) {
        try {
            return objectMapper.readValue(rawJson, Object.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("not a JSON value: " + rawJson, ex);
        }
    }

    private void remember(Long playerId, TokenSubject subject) {
        scenarioContext.putMemo(VALID_TOKEN_PLAYER_ID, playerId);
        scenarioContext.putMemo(VALID_TOKEN_SUBJECT, subject);
    }
}
