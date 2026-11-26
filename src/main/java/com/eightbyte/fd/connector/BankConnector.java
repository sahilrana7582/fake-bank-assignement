package com.eightbyte.fd.connector;

import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.connector.model.BankCreateFdRequest;
import com.eightbyte.fd.connector.model.BankFdResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Optional;

// Wraps the calls to the bank. The rest of our code never sees HTTP details.
@Component
public class BankConnector {

    private final RestClient bankRestClient;

    // Wraps EVERY bank call. When open, we answer BANK_UNAVAILABLE at once without calling the bank.
    private final CircuitBreaker bankCircuitBreaker;

    // Status reads are safe to repeat, so they are retried once on a connection failure (PDF Part 4).
    // The create call never uses this retry: it moves money.
    private final Retry statusReadRetry = Retry.of("bankStatusRead", RetryConfig.custom()
            .maxAttempts(2)   // first try + one retry
            .retryOnException(BankConnector::isConnectionFailure)
            .build());

    public BankConnector(RestClient bankRestClient, CircuitBreaker bankCircuitBreaker) {
        this.bankRestClient = bankRestClient;
        this.bankCircuitBreaker = bankCircuitBreaker;
    }

    /**
     * Asks the bank for the status of a transaction: GET /transactions/{transactionRef}.
     *
     * @return the bank's answer (SUCCESS or FAILED), or empty if the bank does not know this transactionRef (404)
     * @throws CommonApiException BANK_UNAVAILABLE if the bank is down (503), unreachable, too slow,
     *                            or the circuit breaker is open
     */
    public Optional<BankFdResponse> getTransaction(String transactionRef) {
        try {
            // Retry -> circuit breaker -> HTTP call: every attempt is counted by the circuit breaker.
            return Optional.of(statusReadRetry.executeSupplier(() ->
                    bankCircuitBreaker.executeSupplier(() -> fetchTransaction(transactionRef))));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (CallNotPermittedException | RestClientException e) {
            throw bankUnavailable(transactionRef);
        }
    }

    /**
     * Asks the bank to open an FD: POST /fd. NEVER retried, because it moves money.
     *
     * @return the bank's answer: SUCCESS (with fdAccountNumber) or FAILED (with reason, e.g. INSUFFICIENT_FUNDS)
     * @throws CommonApiException DUPLICATE_TRANSACTION if the bank already processed this transactionRef (409);
     *                            REQUEST_TIMEOUT if the bank did not answer in time (the FD may already exist);
     *                            BANK_UNAVAILABLE if the bank is down (503), could not be reached,
     *                            or the circuit breaker is open
     */
    public BankFdResponse createFd(BankCreateFdRequest request) {
        String transactionRef = request.transactionRef();
        try {
            // Circuit breaker only, no retry.
            return bankCircuitBreaker.executeSupplier(() -> bankRestClient.post()
                    .uri("/fd")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(BankFdResponse.class));
        } catch (CallNotPermittedException e) {
            throw bankUnavailable(transactionRef);
        } catch (HttpClientErrorException.Conflict e) {
            throw new CommonApiException(
                    ErrorType.DUPLICATE_TRANSACTION,
                    "Transaction already processed",
                    transactionRef,
                    List.of()
            );
        } catch (RestClientException e) {
            if (isTimeout(e)) {
                // We don't know if the bank opened the FD. The caller must check the status later.
                throw new CommonApiException(
                        ErrorType.REQUEST_TIMEOUT,
                        "Bank did not answer in time",
                        transactionRef,
                        List.of()
                );
            }
            throw bankUnavailable(transactionRef);
        }
    }

    private BankFdResponse fetchTransaction(String transactionRef) {
        return bankRestClient.get()
                .uri("/transactions/{transactionRef}", transactionRef)
                .retrieve()
                .body(BankFdResponse.class);
    }

    // Connection failure = could not connect, or the connection broke (e.g. refused, reset).
    // A read timeout is NOT one: the bank is only slow, and retrying would just wait again.
    private static boolean isConnectionFailure(Throwable e) {
        return e instanceof RestClientException ex && ex.getMostSpecificCause() instanceof SocketException;
    }

    // Spring wraps a timeout in different RestClientException types, so check the root cause.
    private static boolean isTimeout(RestClientException e) {
        return e.getMostSpecificCause() instanceof SocketTimeoutException;
    }

    private static CommonApiException bankUnavailable(String transactionRef) {
        return new CommonApiException(
                ErrorType.BANK_UNAVAILABLE,
                "Bank system is unavailable",
                transactionRef,
                List.of()
        );
    }
}
