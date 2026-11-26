package com.eightbyte.fd.connector.model;

// What WE SEND to the bank to open an FD (POST /fd).
public record BankCreateFdRequest(
        String transactionRef,
        String customerRef,
        String sourceAccount,
        Integer amount,
        Integer tenureMonths
) {}
