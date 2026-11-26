package com.eightbyte.fd.fakebank.model;

import com.fasterxml.jackson.annotation.JsonInclude;

// Null fields are left out of the JSON, so the body matches the bank's documented shape:
// SUCCESS has no "reason", FAILED has no "fdAccountNumber".
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FakeBankResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason
) {}
