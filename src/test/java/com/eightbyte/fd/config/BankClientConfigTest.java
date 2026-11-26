package com.eightbyte.fd.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Starts the real app, because bankRestClient calls the fake bank over HTTP on our own port.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
class BankClientConfigTest {

    // bank.base-url is http://localhost:${server.port}/fake-bank, so run the app on a free port
    // and the bank URL follows it.
    private static final int PORT = TestSocketUtils.findAvailableTcpPort();

    @DynamicPropertySource
    static void serverPort(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> PORT);
    }

    @Autowired
    private RestClient bankRestClient;

    @Test
    void callsTheBankAtTheConfiguredUrl() {
        String response = bankRestClient.post()
                .uri("/fd")
                .contentType(MediaType.APPLICATION_JSON)
                .body(createFdJson("FD0000000000000CFG01", 25000))
                .retrieve()
                .body(String.class);

        assertTrue(response.contains("\"status\":\"SUCCESS\""), response);
    }

    @Test
    void readTimeoutFromConfigStopsWaitingAfterTwoSeconds() {
        long start = System.nanoTime();

        // Amount 999: the fake bank waits 5 seconds before answering.
        // Spring may wrap the timeout in different RestClientException types depending on where it happens,
        // so the reliable check is the root cause: SocketTimeoutException.
        RestClientException ex = assertThrows(RestClientException.class, () -> bankRestClient.post()
                .uri("/fd")
                .contentType(MediaType.APPLICATION_JSON)
                .body(createFdJson("FD0000000000000CFG02", 999))
                .retrieve()
                .body(String.class));

        Duration waited = Duration.ofNanos(System.nanoTime() - start);
        assertInstanceOf(SocketTimeoutException.class, ex.getMostSpecificCause());
        assertTrue(waited.compareTo(Duration.ofMillis(1900)) >= 0 && waited.compareTo(Duration.ofSeconds(4)) < 0,
                "expected about 2s, waited " + waited.toMillis() + " ms");
    }

    private static String createFdJson(String transactionRef, int amount) {
        return """
                {"transactionRef": "%s", "customerRef": "CUST-1001", "sourceAccount": "501234567890",
                 "amount": %d, "tenureMonths": 12}
                """.formatted(transactionRef, amount);
    }
}
