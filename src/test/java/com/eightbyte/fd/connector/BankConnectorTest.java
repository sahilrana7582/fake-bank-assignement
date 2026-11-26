package com.eightbyte.fd.connector;

import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.config.BankCircuitBreakerConfig;
import com.eightbyte.fd.connector.model.BankCreateFdRequest;
import com.eightbyte.fd.connector.model.BankFdResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

// The bank is replaced by MockRestServiceServer: each test lists exactly which calls the bank must receive,
// and bank.verify() fails if a call was missing. An extra, unexpected call fails the test straight away.
class BankConnectorTest {

    private static final String TRANSACTION_REF = "FD1a2b3c4d5e6f7a8b9c";
    private static final String STATUS_URL = "http://bank.test/transactions/" + TRANSACTION_REF;
    private static final String CREATE_URL = "http://bank.test/fd";

    private MockRestServiceServer bank;
    private CircuitBreaker circuitBreaker;
    private BankConnector bankConnector;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://bank.test");
        bank = MockRestServiceServer.bindTo(builder).build();
        // The real circuit breaker settings from the app: 5 failures in a row, open for 30 seconds.
        circuitBreaker = new BankCircuitBreakerConfig().bankCircuitBreaker(5, Duration.ofSeconds(30));
        bankConnector = new BankConnector(builder.build(), circuitBreaker);
    }

    // ---------- getTransaction ----------

    @Test
    void getTransactionReturnsTheBankAnswerWhenFound() {
        bank.expect(requestTo(STATUS_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234","maskedSourceAccount":"XXXXXXXX7890"}
                        """, MediaType.APPLICATION_JSON));

        Optional<BankFdResponse> result = bankConnector.getTransaction(TRANSACTION_REF);

        assertEquals(Optional.of(new BankFdResponse(TRANSACTION_REF, "SUCCESS", "FD9000001234", null, "XXXXXXXX7890")), result);
        bank.verify();
    }

    @Test
    void getTransactionReturnsFailedWithReason() {
        bank.expect(requestTo(STATUS_URL))
                .andRespond(withSuccess("""
                        {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"FAILED","reason":"INSUFFICIENT_FUNDS","maskedSourceAccount":"XXXXXXXX7890"}
                        """, MediaType.APPLICATION_JSON));

        Optional<BankFdResponse> result = bankConnector.getTransaction(TRANSACTION_REF);

        assertEquals(Optional.of(new BankFdResponse(TRANSACTION_REF, "FAILED", null, "INSUFFICIENT_FUNDS", "XXXXXXXX7890")), result);
        bank.verify();
    }

    @Test
    void getTransactionReturnsEmptyWhenBankDoesNotKnowTheRef() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withResourceNotFound());

        assertEquals(Optional.empty(), bankConnector.getTransaction(TRANSACTION_REF));
        bank.verify();
    }

    @Test
    void getTransactionBankDownIsBankUnavailableAndNotRetried() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withServiceUnavailable());

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> bankConnector.getTransaction(TRANSACTION_REF));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        assertEquals(TRANSACTION_REF, ex.getTransactionRef());
        bank.verify();
    }

    @Test
    void getTransactionIsRetriedOnceOnConnectionFailure() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withException(new ConnectException("Connection refused")));
        bank.expect(requestTo(STATUS_URL)).andRespond(withSuccess("""
                {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234","maskedSourceAccount":"XXXXXXXX7890"}
                """, MediaType.APPLICATION_JSON));

        Optional<BankFdResponse> result = bankConnector.getTransaction(TRANSACTION_REF);

        assertEquals("SUCCESS", result.orElseThrow().status());
        bank.verify();
    }

    @Test
    void getTransactionConnectionFailureTwiceIsBankUnavailable() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withException(new ConnectException("Connection refused")));
        bank.expect(requestTo(STATUS_URL)).andRespond(withException(new ConnectException("Connection refused")));

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> bankConnector.getTransaction(TRANSACTION_REF));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        bank.verify();
    }

    @Test
    void getTransactionReadTimeoutIsBankUnavailableAndNotRetried() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> bankConnector.getTransaction(TRANSACTION_REF));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        bank.verify();
    }

    // ---------- createFd ----------

    @Test
    void createFdSendsTheRequestAndReturnsSuccess() {
        bank.expect(requestTo(CREATE_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","customerRef":"CUST-1001",
                         "sourceAccount":"501234567890","amount":25000,"tenureMonths":12}
                        """, JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                        {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234","maskedSourceAccount":"XXXXXXXX7890"}
                        """, MediaType.APPLICATION_JSON));

        BankFdResponse response = bankConnector.createFd(createRequest());

        assertEquals(new BankFdResponse(TRANSACTION_REF, "SUCCESS", "FD9000001234", null, "XXXXXXXX7890"), response);
        bank.verify();
    }

    @Test
    void createFdReturnsFailedWithReason() {
        bank.expect(requestTo(CREATE_URL)).andRespond(withSuccess("""
                {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"FAILED","reason":"INSUFFICIENT_FUNDS","maskedSourceAccount":"XXXXXXXX7890"}
                """, MediaType.APPLICATION_JSON));

        BankFdResponse response = bankConnector.createFd(createRequest());

        assertEquals(new BankFdResponse(TRANSACTION_REF, "FAILED", null, "INSUFFICIENT_FUNDS", "XXXXXXXX7890"), response);
        bank.verify();
    }

    @Test
    void createFdDuplicateIsDuplicateTransaction() {
        bank.expect(requestTo(CREATE_URL)).andRespond(withStatus(HttpStatus.CONFLICT));

        CommonApiException ex = assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.DUPLICATE_TRANSACTION, ex.getReasonCode());
        assertEquals(TRANSACTION_REF, ex.getTransactionRef());
        bank.verify();
    }

    @Test
    void createFdBankDownIsBankUnavailable() {
        bank.expect(requestTo(CREATE_URL)).andRespond(withServiceUnavailable());

        CommonApiException ex = assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        bank.verify();
    }

    @Test
    void createFdReadTimeoutIsRequestTimeoutAndNotRetried() {
        bank.expect(requestTo(CREATE_URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

        CommonApiException ex = assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.REQUEST_TIMEOUT, ex.getReasonCode());
        assertEquals(TRANSACTION_REF, ex.getTransactionRef());
        bank.verify();
    }

    @Test
    void createFdIsNeverRetriedEvenOnConnectionFailure() {
        // Exactly ONE call is expected. A retry would be a second call, which fails this test.
        bank.expect(requestTo(CREATE_URL)).andRespond(withException(new ConnectException("Connection refused")));

        CommonApiException ex = assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        bank.verify();
    }

    // ---------- circuit breaker ----------

    @Test
    void scenario7_fiveBankDownRequestsOpenTheCircuitAndTheNextOneSkipsTheBank() {
        // Each deposit request with amount 500 = status check (404, bank is up) + create (503, bank down).
        for (int i = 0; i < 5; i++) {
            bank.expect(requestTo(STATUS_URL)).andRespond(withResourceNotFound());
            bank.expect(requestTo(CREATE_URL)).andRespond(withServiceUnavailable());
        }
        for (int i = 0; i < 5; i++) {
            assertTrue(bankConnector.getTransaction(TRANSACTION_REF).isEmpty());
            assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));
        }
        assertEquals(CircuitBreaker.State.OPEN, circuitBreaker.getState());

        // Next request: BANK_UNAVAILABLE at once. The bank gets NO call (an extra call would fail this test).
        CommonApiException statusEx = assertThrows(CommonApiException.class,
                () -> bankConnector.getTransaction(TRANSACTION_REF));
        CommonApiException createEx = assertThrows(CommonApiException.class,
                () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.BANK_UNAVAILABLE, statusEx.getReasonCode());
        assertEquals(ErrorType.BANK_UNAVAILABLE, createEx.getReasonCode());
        bank.verify();
    }

    @Test
    void timeoutsAlsoCountAsFailures() {
        bank.expect(ExpectedCount.times(5), requestTo(CREATE_URL))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        for (int i = 0; i < 5; i++) {
            assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));
        }

        assertEquals(CircuitBreaker.State.OPEN, circuitBreaker.getState());
        bank.verify();
    }

    @Test
    void aSuccessInBetweenKeepsTheCircuitClosed() {
        // 4 failures, 1 success, 1 failure: never 5 failures IN A ROW.
        bank.expect(ExpectedCount.times(4), requestTo(CREATE_URL)).andRespond(withServiceUnavailable());
        bank.expect(requestTo(CREATE_URL)).andRespond(withSuccess("""
                {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234","maskedSourceAccount":"XXXXXXXX7890"}
                """, MediaType.APPLICATION_JSON));
        bank.expect(requestTo(CREATE_URL)).andRespond(withServiceUnavailable());

        for (int i = 0; i < 4; i++) {
            assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));
        }
        bankConnector.createFd(createRequest());
        assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(CircuitBreaker.State.CLOSED, circuitBreaker.getState());
        bank.verify();
    }

    @Test
    void afterTheOpenDurationOneTrialCallGoesThroughAndSuccessClosesTheCircuit() throws InterruptedException {
        // Same settings, but open for only 100 ms so the test does not wait 30 seconds.
        RestClient.Builder builder = RestClient.builder().baseUrl("http://bank.test");
        MockRestServiceServer shortBank = MockRestServiceServer.bindTo(builder).build();
        CircuitBreaker shortCircuit = new BankCircuitBreakerConfig().bankCircuitBreaker(5, Duration.ofMillis(100));
        BankConnector connector = new BankConnector(builder.build(), shortCircuit);

        shortBank.expect(ExpectedCount.times(5), requestTo(CREATE_URL)).andRespond(withServiceUnavailable());
        shortBank.expect(requestTo(CREATE_URL)).andRespond(withSuccess("""
                {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234","maskedSourceAccount":"XXXXXXXX7890"}
                """, MediaType.APPLICATION_JSON));

        for (int i = 0; i < 5; i++) {
            assertThrows(CommonApiException.class, () -> connector.createFd(createRequest()));
        }
        assertEquals(CircuitBreaker.State.OPEN, shortCircuit.getState());

        Thread.sleep(150);
        BankFdResponse response = connector.createFd(createRequest());

        assertEquals("SUCCESS", response.status());
        assertEquals(CircuitBreaker.State.CLOSED, shortCircuit.getState());
        shortBank.verify();
    }

    private static BankCreateFdRequest createRequest() {
        return new BankCreateFdRequest(TRANSACTION_REF, "CUST-1001", "501234567890", 25000, 12);
    }
}
