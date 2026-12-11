package com.crowdsiege.api.cucumber;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Replaces gateways (clock, ECPay gateway) with scenario-controlled stubs.
 */
@TestConfiguration
public class TestStubConfiguration {

    @Bean
    @Primary
    public MutableClock mutableClock() {
        return new MutableClock();
    }

    @Bean
    @Primary
    public StubEcpayGateway stubEcpayGateway(com.crowdsiege.api.config.EcpayProperties ecpayProperties) {
        return new StubEcpayGateway(ecpayProperties);
    }
}
