package com.eightbyte.fd.common;

// What OUR API RETURNS for POST /v1/deposits and GET /v1/deposits/{transactionRef}.
// Same shape for every outcome: all 5 fields are always present, null when not relevant.
// status is one of SUCCESS, FAILED, PENDING.
public record DepositResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reasonCode,
        String maskedSourceAccount
) {}
