package com.eightbyte.fd.logging;

import com.eightbyte.fd.service.TransactionRefGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Real app on a free port, real HTTP calls, and everything the app prints is captured and checked.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingFilterTest {

    private static final int PORT = TestSocketUtils.findAvailableTcpPort();
    private static final String SOURCE_ACCOUNT = "501234567890";

    @DynamicPropertySource
    static void serverPort(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> PORT);
    }

    private final RestClient client = RestClient.builder().baseUrl("http://localhost:" + PORT).build();

    @Test
    void writesOneLineWithTransactionRefOutcomeAndTime(CapturedOutput output) {
        String key = UUID.randomUUID().toString();
        String expectedRef = new TransactionRefGenerator().generate("novio", key);

        HttpStatusCode status = postDeposit(key, 25000, 12);

        assertEquals(200, status.value());
        List<String> lines = requestLogLines(output);
        assertEquals(1, lines.size(), "expected exactly one request log line, got: " + lines);
        String line = lines.get(0);
        assertTrue(line.contains("POST /v1/deposits status=200"), line);
        assertTrue(line.contains("transactionRef=" + expectedRef), line);
        assertTrue(line.contains("outcome=SUCCESS"), line);
        assertTrue(line.matches(".*timeMs=\\d+.*"), line);
    }

    @Test
    void errorRequestsAreLoggedToo(CapturedOutput output) {
        HttpStatusCode status = postDeposit(UUID.randomUUID().toString(), 25000, 3);

        assertEquals(400, status.value());
        List<String> lines = requestLogLines(output);
        assertEquals(1, lines.size(), "expected exactly one request log line, got: " + lines);
        assertTrue(lines.get(0).contains("status=400"), lines.get(0));
        assertTrue(lines.get(0).contains("outcome=INVALID_REQUEST"), lines.get(0));
    }

    @Test
    void fullAccountNumberIsNeverLogged(CapturedOutput output) {
        postDeposit(UUID.randomUUID().toString(), 25000, 12);  // success
        postDeposit(UUID.randomUUID().toString(), 13, 12);     // business rejection
        postDeposit(UUID.randomUUID().toString(), 500, 12);    // bank down
        postDeposit(UUID.randomUUID().toString(), 5, 12);      // invalid amount

        assertEquals(4, requestLogLines(output).size());
        assertFalse(output.getAll().contains(SOURCE_ACCOUNT), "full account number found in the log");
    }

    private HttpStatusCode postDeposit(String idempotencyKey, int amount, int tenureMonths) {
        return client.post()
                .uri("/v1/deposits")
                .header("Idempotency-Key", idempotencyKey)
                .header("X-Client-Id", "novio")
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"customerRef": "CUST-1001", "sourceAccount": "%s", "amount": %d, "tenureMonths": %d}
                        """.formatted(SOURCE_ACCOUNT, amount, tenureMonths))
                .exchange((request, response) -> response.getStatusCode());
    }

    // Lines written by RequestLoggingFilter during this test ("timeMs=" appears only in the request log line).
    private static List<String> requestLogLines(CapturedOutput output) {
        return output.getAll().lines()
                .filter(line -> line.contains("timeMs="))
                .toList();
    }
}
