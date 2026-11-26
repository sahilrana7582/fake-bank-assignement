package com.eightbyte.fd.fakebank.model;

import com.fasterxml.jackson.annotation.JsonInclude;

// Body the fake bank RETURNS from POST /fake-bank/fd and GET /fake-bank/transactions/{transactionRef}.
// It is also what the bank stores, so the source account is kept ONLY in masked form (e.g. XXXXXXXX7890).
// Null fields are left out of the JSON: SUCCESS has no "reason", FAILED has no "fdAccountNumber".
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FakeBankFdResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason,
        String maskedSourceAccount
) {}
