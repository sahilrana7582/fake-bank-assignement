package com.eightbyte.fd.actuator;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.stereotype.Component;

// GET /actuator/bankcircuitbreaker -> current state of the bank circuit breaker (bonus 2).
@Component
@Endpoint(id = "bankcircuitbreaker")
public class BankCircuitBreakerEndpoint {

    private final CircuitBreaker bankCircuitBreaker;

    public BankCircuitBreakerEndpoint(CircuitBreaker bankCircuitBreaker) {
        this.bankCircuitBreaker = bankCircuitBreaker;
    }

    @ReadOperation
    public BankCircuitBreakerStatus status() {
        CircuitBreaker.Metrics metrics = bankCircuitBreaker.getMetrics();
        return new BankCircuitBreakerStatus(
                bankCircuitBreaker.getState().name(),
                metrics.getNumberOfFailedCalls(),
                metrics.getNumberOfSuccessfulCalls(),
                metrics.getNumberOfNotPermittedCalls()
        );
    }

    /**
     * @param state               CLOSED (calling the bank), OPEN (not calling the bank), HALF_OPEN (trying one call)
     * @param failedCalls         failed bank calls among the last calls the breaker looks at
     * @param successfulCalls     successful bank calls among those
     * @param notPermittedCalls   calls answered at once without calling the bank, because the breaker was open
     */
    public record BankCircuitBreakerStatus(
            String state,
            int failedCalls,
            int successfulCalls,
            long notPermittedCalls
    ) {}
}
