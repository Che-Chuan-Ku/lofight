package com.crowdsiege.api.steps.economy.commands;

import com.crowdsiege.api.cucumber.ScenarioContext;
import com.crowdsiege.api.steps.helpers.ApiClient;
import com.crowdsiege.api.steps.helpers.ConcurrentRequests;
import io.cucumber.java.en.When;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

public class ClaimAdRewardSteps {

    private static final String PATH = "/players/me/ad-rewards";

    @Autowired
    private ApiClient apiClient;

    @Autowired
    private ScenarioContext scenarioContext;

    @When("領取廣告獎勵")
    public void 領取廣告獎勵() {
        scenarioContext.setLastResponse(claim(scenarioContext.getAccessToken()));
    }

    @When("同時送出 {int} 次廣告獎勵領取")
    public void 同時送出次廣告獎勵領取(int times) {
        String accessToken = scenarioContext.getAccessToken();
        List<Supplier<ResponseEntity<String>>> requests = IntStream.range(0, times)
                .<Supplier<ResponseEntity<String>>>mapToObj(i -> () -> claim(accessToken))
                .toList();
        scenarioContext.setConcurrentResponses(ConcurrentRequests.runTogether(requests));
    }

    private ResponseEntity<String> claim(String accessToken) {
        // SSO phase 2: no request body (the device id is no longer sent).
        return apiClient.post(PATH, null, accessToken);
    }
}
