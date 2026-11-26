package com.eightbyte.fd;

import com.eightbyte.fd.fakebank.FakeBankService;
import com.eightbyte.fd.fakebank.model.FakeBankCreateFdRequest;
import com.eightbyte.fd.service.TransactionRefGenerator;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.TestSocketUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * The PDF's "Scenarios your solution must handle" table, one test per row, end to end:
 * real app on a free port -> real HTTP to POST/GET /v1/deposits -> real HTTP to the fake bank.
 * <p>
 * The fake bank's service is a Mockito spy: it behaves exactly the same, but lets the tests count
 * how often the bank was really reached (e.g. "the bank's create is not called again").
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.MethodName.class)
class DepositScenariosTest {

    private static final int PORT = TestSocketUtils.findAvailableTcpPort();
    private static final String CLIENT_ID = "novio";
    private static final String SOURCE_ACCOUNT = "501234567890";
    private static final String MASKED_ACCOUNT = "XXXXXXXX7890";

    @DynamicPropertySource
    static void serverPort(DynamicPropertyRegistry registry) {
        // bank.base-url is http://localhost:${server.port}/fake-bank, so the bank URL follows this port.
        registry.add("server.port", () -> PORT);
    }

    @MockitoSpyBean
    private FakeBankService fakeBankService;

    @Autowired
    private CircuitBreaker bankCircuitBreaker;

    private final RestClient client = RestClient.builder().baseUrl("http://localhost:" + PORT).build();
    private final TransactionRefGenerator transactionRefGenerator = new TransactionRefGenerator();

    @BeforeEach
    void closeCircuitBreaker() {
        // Timeouts and 503s from earlier tests must not leak into the next test.
        bankCircuitBreaker.reset();
    }

    @AfterEach
    void scenario11_logsNeverContainTheFullAccountNumber(CapturedOutput output) {
        assertFalse(output.getAll().contains(SOURCE_ACCOUNT), "full account number found in the log");
    }

    @Test
    void scenario01_validRequest_returnsSuccessWithFdNumberAndMaskedAccount() {
        String key = newKey();

        ResponseEntity<Map<String, Object>> response = postDeposit(key, 25000, 12);

        assertEquals(200, response.getStatusCode().value());
        Map<String, Object> body = response.getBody();
        assertEquals(refFor(key), body.get("transactionRef"));
        assertEquals("SUCCESS", body.get("status"));
        assertTrue(((String) body.get("fdAccountNumber")).matches("FD\\d{10}"), "fdAccountNumber: " + body);
        assertTrue(body.containsKey("reasonCode"));
        assertNull(body.get("reasonCode"));
        assertEquals(MASKED_ACCOUNT, body.get("maskedSourceAccount"));
    }

    @Test
    void scenario02_sameKeyAgain_returnsSameSuccess_bankCreateNotCalledAgain() {
        String key = newKey();

        ResponseEntity<Map<String, Object>> first = postDeposit(key, 25000, 12);
        ResponseEntity<Map<String, Object>> second = postDeposit(key, 25000, 12);

        assertEquals(200, first.getStatusCode().value());
        assertEquals(200, second.getStatusCode().value());
        assertEquals(first.getBody(), second.getBody());
        verify(fakeBankService, times(1)).save(withRef(refFor(key)));
    }

    @Test
    void scenario03_amount13_returnsFailedInsufficientFunds_retryReturnsSameResult() {
        String key = newKey();

        ResponseEntity<Map<String, Object>> first = postDeposit(key, 13, 12);
        ResponseEntity<Map<String, Object>> retry = postDeposit(key, 13, 12);

        assertEquals(200, first.getStatusCode().value());
        assertEquals("FAILED", first.getBody().get("status"));
        assertEquals("INSUFFICIENT_FUNDS", first.getBody().get("reasonCode"));
        assertNull(first.getBody().get("fdAccountNumber"));
        assertEquals(200, retry.getStatusCode().value());
        assertEquals(first.getBody(), retry.getBody());
        verify(fakeBankService, times(1)).save(withRef(refFor(key)));
    }

    @Test
    void scenario04_slowBank_returns202PendingWithTransactionRef() {
        String key = newKey();
        long start = System.nanoTime();

        ResponseEntity<Map<String, Object>> response = postDeposit(key, 999, 12);

        Duration took = Duration.ofNanos(System.nanoTime() - start);
        assertEquals(202, response.getStatusCode().value());
        assertEquals("PENDING", response.getBody().get("status"));
        assertEquals(refFor(key), response.getBody().get("transactionRef"));
        assertEquals(MASKED_ACCOUNT, response.getBody().get("maskedSourceAccount"));
        // We gave up after our 2-second read timeout, not after the bank's 5 seconds.
        assertTrue(took.compareTo(Duration.ofMillis(1900)) >= 0 && took.compareTo(Duration.ofSeconds(4)) < 0,
                "took " + took.toMillis() + " ms");
    }

    @Test
    void scenario05_retryOfScenario4_returnsSuccessFoundThroughStatusApi_noSecondFd() {
        String key = newKey();
        ResponseEntity<Map<String, Object>> pending = postDeposit(key, 999, 12);
        assertEquals(202, pending.getStatusCode().value());

        ResponseEntity<Map<String, Object>> retry = postDeposit(key, 999, 12);

        assertEquals(200, retry.getStatusCode().value());
        assertEquals("SUCCESS", retry.getBody().get("status"));
        assertEquals(refFor(key), retry.getBody().get("transactionRef"));
        assertTrue(((String) retry.getBody().get("fdAccountNumber")).matches("FD\\d{10}"));
        // Found through the bank's status API, and the bank's create ran only once: no second FD.
        verify(fakeBankService, atLeastOnce()).getTransaction(refFor(key));
        verify(fakeBankService, times(1)).save(withRef(refFor(key)));

        // The caller can also check by transactionRef; the bank's record includes the masked account.
        ResponseEntity<Map<String, Object>> status = getDeposit(refFor(key));
        assertEquals(200, status.getStatusCode().value());
        assertEquals("SUCCESS", status.getBody().get("status"));
        assertEquals(MASKED_ACCOUNT, status.getBody().get("maskedSourceAccount"));
    }

    @Test
    void scenario06_bankDown_returns503BankUnavailableSoft() {
        String key = newKey();

        ResponseEntity<Map<String, Object>> response = postDeposit(key, 500, 12);

        assertEquals(503, response.getStatusCode().value());
        assertEquals("BANK_UNAVAILABLE", response.getBody().get("reasonCode"));
        assertEquals("SOFT", response.getBody().get("rejectType"));
        assertEquals(refFor(key), response.getBody().get("transactionRef"));
    }

    @Test
    void scenario07_bankDownFiveTimesInARow_nextRequestAnswers503WithoutCallingTheBank() {
        for (int i = 0; i < 5; i++) {
            assertEquals(503, postDeposit(newKey(), 500, 12).getStatusCode().value());
        }
        clearInvocations(fakeBankService);

        // A normal amount: if the bank were called, it would answer SUCCESS.
        ResponseEntity<Map<String, Object>> next = postDeposit(newKey(), 25000, 12);

        assertEquals(503, next.getStatusCode().value());
        assertEquals("BANK_UNAVAILABLE", next.getBody().get("reasonCode"));
        assertEquals("SOFT", next.getBody().get("rejectType"));
        verifyNoInteractions(fakeBankService);
    }

    @Test
    void scenario08_invalidInput_returns400WithFieldErrorsHard() {
        ResponseEntity<Map<String, Object>> response = postDeposit(newKey(), 25000, 3);

        assertEquals(400, response.getStatusCode().value());
        assertEquals("INVALID_REQUEST", response.getBody().get("reasonCode"));
        assertEquals("HARD", response.getBody().get("rejectType"));
        assertEquals(List.of(Map.of("field", "tenureMonths", "message", "Tenure must be between 6 and 60 months")),
                response.getBody().get("errors"));
        verifyNoInteractions(fakeBankService);
    }

    @Test
    void scenario09_missingIdempotencyKey_returns400() {
        ResponseEntity<Map<String, Object>> response = postDeposit(null, 25000, 12);

        assertEquals(400, response.getStatusCode().value());
        assertEquals("INVALID_REQUEST", response.getBody().get("reasonCode"));
        assertEquals(List.of(Map.of("field", "Idempotency-Key", "message", "Idempotency-Key header is required")),
                response.getBody().get("errors"));
        verifyNoInteractions(fakeBankService);
    }

    @Test
    void scenario10_getUnknownRef_returns404() {
        ResponseEntity<Map<String, Object>> response = getDeposit("FD000000000000000000");

        assertEquals(404, response.getStatusCode().value());
        assertEquals("NOT_FOUND", response.getBody().get("reasonCode"));
        assertEquals("FD000000000000000000", response.getBody().get("transactionRef"));
    }

    @Test
    void scenario11_anyScenario_logsContainNoFullAccountNumber(CapturedOutput output) {
        postDeposit(newKey(), 25000, 12);  // success
        postDeposit(newKey(), 13, 12);     // business rejection
        postDeposit(newKey(), 500, 12);    // bank down
        postDeposit(newKey(), 5, 12);      // invalid amount

        assertTrue(output.getAll().contains("POST /v1/deposits"), "request log lines expected");
        assertFalse(output.getAll().contains(SOURCE_ACCOUNT), "full account number found in the log");
    }

    // ---------- helpers ----------

    private ResponseEntity<Map<String, Object>> postDeposit(String idempotencyKey, int amount, int tenureMonths) {
        return client.post()
                .uri("/v1/deposits")
                .headers(headers -> {
                    if (idempotencyKey != null) {
                        headers.set("Idempotency-Key", idempotencyKey);
                    }
                    headers.set("X-Client-Id", CLIENT_ID);
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"customerRef": "CUST-1001", "sourceAccount": "%s", "amount": %d, "tenureMonths": %d}
                        """.formatted(SOURCE_ACCOUNT, amount, tenureMonths))
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })   // every status is checked by the test
                .toEntity(new ParameterizedTypeReference<>() { });
    }

    private ResponseEntity<Map<String, Object>> getDeposit(String transactionRef) {
        return client.get()
                .uri("/v1/deposits/{transactionRef}", transactionRef)
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(new ParameterizedTypeReference<>() { });
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private String refFor(String idempotencyKey) {
        return transactionRefGenerator.generate(CLIENT_ID, idempotencyKey);
    }

    private static FakeBankCreateFdRequest withRef(String transactionRef) {
        return argThat(request -> request != null && transactionRef.equals(request.transactionRef()));
    }
}
