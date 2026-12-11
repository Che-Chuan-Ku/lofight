package com.crowdsiege.api.steps.account.query;

import com.crowdsiege.api.cucumber.ScenarioContext;
import com.crowdsiege.api.steps.helpers.ApiClient;
import io.cucumber.java.en.When;
import com.crowdsiege.api.steps.helpers.ConcurrentRequests;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

public class GetMyProgressSteps {

    @Autowired
    private ApiClient apiClient;

    @Autowired
    private ScenarioContext scenarioContext;

    @When("查詢玩家進度")
    public void 查詢玩家進度() {
        scenarioContext.setLastResponse(apiClient.get("/players/me", scenarioContext.getAccessToken()));
    }

    @When("同時送出 {int} 次查詢玩家進度")
    public void 同時送出次查詢玩家進度(int times) {
        String accessToken = scenarioContext.getAccessToken();
        List<Supplier<ResponseEntity<String>>> requests = IntStream.range(0, times)
                .<Supplier<ResponseEntity<String>>>mapToObj(i -> () -> apiClient.get("/players/me", accessToken))
                .toList();
        scenarioContext.setConcurrentResponses(ConcurrentRequests.runTogether(requests));
    }
}
