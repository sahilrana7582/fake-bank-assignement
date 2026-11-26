package com.eightbyte.fd.fakebank.model;

import com.fasterxml.jackson.annotation.JsonInclude;

// Body the fake bank RETURNS from POST /fake-bank/fd and GET /fake-bank/transactions/{transactionRef}.
// Null fields are left out of the JSON, so the body matches the bank's documented shape:
// SUCCESS has no "reason", FAILED has no "fdAccountNumber".
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FakeBankFdResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason
) {}
