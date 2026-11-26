package com.eightbyte.fd.fakebank.model;

// Body the fake bank RECEIVES on POST /fake-bank/fd.
public record FakeBankCreateFdRequest(
        String transactionRef,
        String customerRef,
        String sourceAccount,
        Integer amount,
        Integer tenureMonths
) {}
