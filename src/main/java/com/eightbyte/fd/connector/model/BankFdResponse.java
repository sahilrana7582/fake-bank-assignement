package com.eightbyte.fd.connector.model;

// What WE GET BACK from the bank, for both create FD and status check.
// SUCCESS has fdAccountNumber; FAILED has reason (e.g. INSUFFICIENT_FUNDS).
// maskedSourceAccount is the account the bank recorded for this FD, already masked by the bank.
public record BankFdResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason,
        String maskedSourceAccount
) {}
