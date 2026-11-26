package com.eightbyte.fd.fakebank.model;

public record FakeBankDepositModel(
        String transactionRef,
        String customerRef,
        String sourceAccount,
        Integer amount,
        Integer tenureMonths
) {}
