package com.eightbyte.fd.common;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Checks the JSON matches the PDF's "Response shape for every outcome".
class DepositResponseTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void successHasTheDocumentedShapeWithReasonCodeNull() {
        DepositResponse response = new DepositResponse(
                "FD1a2b3c4d5e6f7a8b9c", "SUCCESS", "FD9000001234", null, "XXXXXXXX7890");

        assertEquals("""
                {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234",\
                "reasonCode":null,"maskedSourceAccount":"XXXXXXXX7890"}""", jsonMapper.writeValueAsString(response));
    }

    @Test
    void failedKeepsAllFieldsWithFdAccountNumberNull() {
        DepositResponse response = new DepositResponse(
                "FD1a2b3c4d5e6f7a8b9c", "FAILED", null, "INSUFFICIENT_FUNDS", "XXXXXXXX7890");

        assertEquals("""
                {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"FAILED","fdAccountNumber":null,\
                "reasonCode":"INSUFFICIENT_FUNDS","maskedSourceAccount":"XXXXXXXX7890"}""", jsonMapper.writeValueAsString(response));
    }
}
