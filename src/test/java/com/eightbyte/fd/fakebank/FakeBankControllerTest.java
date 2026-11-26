package com.eightbyte.fd.fakebank;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FakeBankController.class)
@Import(FakeBankService.class)
class FakeBankControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeBankService fakeBankService;

    @Test
    void createReturnsSuccessWithFdAccountNumber() throws Exception {
        mockMvc.perform(post("/fake-bank/fd")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("FD1a2b3c4d5e6f7a8b9c", 25000)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionRef").value("FD1a2b3c4d5e6f7a8b9c"))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.fdAccountNumber").value(matchesPattern("FD\\d{10}")))
                .andExpect(jsonPath("$.maskedSourceAccount").value("XXXXXXXX7890"))
                .andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Test
    void createWithSameTransactionRefReturns409Duplicate() throws Exception {
        String body = createBody("FD9f8e7d6c5b4a3f2e1d", 25000);
        mockMvc.perform(post("/fake-bank/fd").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        mockMvc.perform(post("/fake-bank/fd").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.reasonCode").value("DUPLICATE_TRANSACTION"))
                .andExpect(jsonPath("$.message").value("Transaction already processed"))
                .andExpect(jsonPath("$.transactionRef").value("FD9f8e7d6c5b4a3f2e1d"));
    }

    @Test
    void amount13ReturnsFailedInsufficientFundsAndIsRecorded() throws Exception {
        mockMvc.perform(post("/fake-bank/fd")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("FD000000000000000013", 13)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionRef").value("FD000000000000000013"))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.reason").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.fdAccountNumber").doesNotExist());

        assertTrue(fakeBankService.find("FD000000000000000013").isPresent());
    }

    @Test
    void amount500Returns503AndRecordsNothing() throws Exception {
        mockMvc.perform(post("/fake-bank/fd")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("FD000000000000000500", 500)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.reasonCode").value("BANK_UNAVAILABLE"))
                .andExpect(jsonPath("$.rejectType").value("SOFT"))
                .andExpect(jsonPath("$.transactionRef").value("FD000000000000000500"));

        assertTrue(fakeBankService.find("FD000000000000000500").isEmpty());
    }

    @Test
    void statusReturnsTheSameBodyAsCreateForSuccess() throws Exception {
        String createResponse = mockMvc.perform(post("/fake-bank/fd")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("FD0000000000000STAT1", 25000)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get("/fake-bank/transactions/FD0000000000000STAT1"))
                .andExpect(status().isOk())
                .andExpect(content().json(createResponse, JsonCompareMode.STRICT));
    }

    @Test
    void statusReturnsTheSameBodyAsCreateForFailed() throws Exception {
        String createResponse = mockMvc.perform(post("/fake-bank/fd")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("FD0000000000000STAT2", 13)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get("/fake-bank/transactions/FD0000000000000STAT2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(content().json(createResponse, JsonCompareMode.STRICT));
    }

    @Test
    void statusForUnknownTransactionRefReturns404NotFound() throws Exception {
        mockMvc.perform(get("/fake-bank/transactions/FD000000000000000000"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.reasonCode").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Transaction not found"))
                .andExpect(jsonPath("$.transactionRef").value("FD000000000000000000"));
    }

    private static String createBody(String transactionRef, int amount) {
        return """
                {
                  "transactionRef": "%s",
                  "customerRef": "CUST-1001",
                  "sourceAccount": "501234567890",
                  "amount": %d,
                  "tenureMonths": 12
                }
                """.formatted(transactionRef, amount);
    }
}
