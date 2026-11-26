package com.eightbyte.fd.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Duration;

@Configuration
public class BankCircuitBreakerConfig {

    /**
     * Circuit breaker for every call to the bank (PDF Part 5): after N failed calls in a row (503, timeout,
     * connection error) stop calling the bank for the open duration and answer 503 at once.
     * Settings come from application.yaml (bank.circuit-breaker.*).
     */
    @Bean
    public CircuitBreaker bankCircuitBreaker(
            @Value("${bank.circuit-breaker.failure-threshold}") int failureThreshold,
            @Value("${bank.circuit-breaker.open-duration}") Duration openDuration
    ) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                // "N failed calls in a row" = look at the last N calls, and open only if all N failed.
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(failureThreshold)
                .minimumNumberOfCalls(failureThreshold)
                .failureRateThreshold(100)
                // Stay open this long, then let one trial call through to see if the bank is back.
                .waitDurationInOpenState(openDuration)
                .permittedNumberOfCallsInHalfOpenState(1)
                // 404 (unknown transactionRef) and 409 (duplicate) are normal bank answers: the bank is up.
                // They count as neither success nor failure, so they never break a run of failures.
                .ignoreExceptions(HttpClientErrorException.NotFound.class, HttpClientErrorException.Conflict.class)
                .build();

        return CircuitBreaker.of("bank", config);
    }
}
