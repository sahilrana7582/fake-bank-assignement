package com.eightbyte.fd.controller;

import com.eightbyte.fd.common.CreateDepositRequest;
import com.eightbyte.fd.common.DepositResponse;
import com.eightbyte.fd.common.ValidationError;
import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.service.DepositService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// HTTP layer only: the service is mocked, so these tests check status codes, headers and the JSON shapes.
@WebMvcTest(DepositController.class)
class DepositControllerTest {

    private static final String REF = "FD85aaa07b493936ae88";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DepositService depositService;

    // ---------- POST /v1/deposits ----------

    @Test
    void successIs200WithTheDocumentedShape() throws Exception {
        when(depositService.createDeposit(any(), any(), any()))
                .thenReturn(new DepositResponse(REF, "SUCCESS", "FD9000001234", null, "XXXXXXXX7890"));

        mockMvc.perform(post("/v1/deposits")
                        .header("Idempotency-Key", "key-123")
                        .header("X-Client-Id", "novio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(25000, 12)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionRef").value(REF))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.fdAccountNumber").value("FD9000001234"))
                .andExpect(jsonPath("$.reasonCode").isEmpty())
                .andExpect(jsonPath("$.maskedSourceAccount").value("XXXXXXXX7890"));

        verify(depositService).createDeposit("novio", "key-123",
                new CreateDepositRequest("CUST-1001", "501234567890", 25000, 12));
    }

    @Test
    void pendingIs202() throws Exception {
        when(depositService.createDeposit(any(), any(), any()))
                .thenReturn(new DepositResponse(REF, "PENDING", null, null, "XXXXXXXX7890"));

        mockMvc.perform(post("/v1/deposits")
                        .header("Idempotency-Key", "key-123")
                        .header("X-Client-Id", "novio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(999, 12)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.transactionRef").value(REF));
    }

    @Test
    void scenario8_invalidTenureIs400WithFieldErrorAndHard() throws Exception {
        mockMvc.perform(post("/v1/deposits")
                        .header("Idempotency-Key", "key-123")
                        .header("X-Client-Id", "novio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(25000, 3)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reasonCode").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.rejectType").value("HARD"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("tenureMonths"))
                .andExpect(jsonPath("$.errors[0].message").value("Tenure must be between 6 and 60 months"));

        verifyNoInteractions(depositService);
    }

    @Test
    void scenario9_missingIdempotencyKeyIs400() throws Exception {
        mockMvc.perform(post("/v1/deposits")
                        .header("X-Client-Id", "novio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(25000, 12)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reasonCode").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.rejectType").value("HARD"))
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"))
                .andExpect(jsonPath("$.errors[0].message").value("Idempotency-Key header is required"));

        verifyNoInteractions(depositService);
    }

    @Test
    void missingClientIdIs400() throws Exception {
        mockMvc.perform(post("/v1/deposits")
                        .header("Idempotency-Key", "key-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(25000, 12)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("X-Client-Id"));

        verifyNoInteractions(depositService);
    }

    @Test
    void decimalAmountIs400() throws Exception {
        mockMvc.perform(post("/v1/deposits")
                        .header("Idempotency-Key", "key-123")
                        .header("X-Client-Id", "novio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("25000.5", 12)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reasonCode").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.rejectType").value("HARD"));

        verifyNoInteractions(depositService);
    }

    @Test
    void validationErrorFromServiceIs400WithItsErrors() throws Exception {
        when(depositService.createDeposit(any(), any(), any())).thenThrow(new CommonApiException(
                ErrorType.INVALID_REQUEST, "Request is invalid", null,
                List.of(new ValidationError("amount", "Amount must be at least 10"))));

        mockMvc.perform(post("/v1/deposits")
                        .header("Idempotency-Key", "key-123")
                        .header("X-Client-Id", "novio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(5, 12)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"))
                .andExpect(jsonPath("$.errors[0].message").value("Amount must be at least 10"));
    }

    @Test
    void scenario6_bankUnavailableIs503Soft() throws Exception {
        when(depositService.createDeposit(any(), any(), any())).thenThrow(new CommonApiException(
                ErrorType.BANK_UNAVAILABLE, "Bank system is unavailable", REF, List.of()));

        mockMvc.perform(post("/v1/deposits")
                        .header("Idempotency-Key", "key-123")
                        .header("X-Client-Id", "novio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(500, 12)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.reasonCode").value("BANK_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("Bank system is unavailable"))
                .andExpect(jsonPath("$.rejectType").value("SOFT"))
                .andExpect(jsonPath("$.transactionRef").value(REF))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void unexpectedErrorIs500InTheSameErrorShape() throws Exception {
        when(depositService.createDeposit(any(), any(), any())).thenThrow(new IllegalStateException("boom"));

        mockMvc.perform(post("/v1/deposits")
                        .header("Idempotency-Key", "key-123")
                        .header("X-Client-Id", "novio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(25000, 12)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.reasonCode").value("INTERNAL_ERROR"));
    }

    @Test
    void wrongHttpMethodKeepsItsStatusInTheSameErrorShape() throws Exception {
        mockMvc.perform(put("/v1/deposits"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.reasonCode").value("INVALID_REQUEST"));
    }

    // ---------- GET /v1/deposits/{transactionRef} ----------

    @Test
    void getFoundIs200() throws Exception {
        when(depositService.getDeposit(REF))
                .thenReturn(new DepositResponse(REF, "SUCCESS", "FD9000001234", null, null));

        mockMvc.perform(get("/v1/deposits/" + REF))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.fdAccountNumber").value("FD9000001234"));
    }

    @Test
    void scenario10_getUnknownRefIs404() throws Exception {
        when(depositService.getDeposit(REF)).thenThrow(new CommonApiException(
                ErrorType.NOT_FOUND, "Transaction not found", REF, List.of()));

        mockMvc.perform(get("/v1/deposits/" + REF))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.reasonCode").value("NOT_FOUND"))
                .andExpect(jsonPath("$.transactionRef").value(REF));
    }

    private static String body(int amount, int tenureMonths) {
        return body(String.valueOf(amount), tenureMonths);
    }

    private static String body(String amount, int tenureMonths) {
        return """
                {"customerRef": "CUST-1001", "sourceAccount": "501234567890", "amount": %s, "tenureMonths": %d}
                """.formatted(amount, tenureMonths);
    }
}
