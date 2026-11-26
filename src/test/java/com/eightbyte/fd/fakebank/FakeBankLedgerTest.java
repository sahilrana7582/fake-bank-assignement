package com.eightbyte.fd.fakebank;

import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.fakebank.model.FakeBankCreateFdRequest;
import com.eightbyte.fd.fakebank.model.FakeBankFdResponse;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FakeBankLedgerTest {

    private static final String TRANSACTION_REF = "FD1a2b3c4d5e6f7a8b9c";

    private final FakeBankLedger ledger = new FakeBankLedger(Duration.ZERO);

    @Test
    void saveReturnsSuccessWithFdAccountNumber() {
        FakeBankFdResponse response = ledger.save(request(TRANSACTION_REF, 25000));

        assertEquals(TRANSACTION_REF, response.transactionRef());
        assertEquals("SUCCESS", response.status());
        assertTrue(response.fdAccountNumber().matches("FD\\d{10}"), "unexpected format: " + response.fdAccountNumber());
        assertNull(response.reason());
    }

    @Test
    void saveWithRepeatedTransactionRefThrowsDuplicate() {
        ledger.save(request(TRANSACTION_REF, 25000));

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> ledger.save(request(TRANSACTION_REF, 25000)));

        assertEquals(ErrorType.DUPLICATE_TRANSACTION, ex.getReasonCode());
    }

    @Test
    void repeatedSaveKeepsTheFirstTransaction() {
        FakeBankFdResponse first = ledger.save(request(TRANSACTION_REF, 25000));

        assertThrows(CommonApiException.class, () -> ledger.save(request(TRANSACTION_REF, 25000)));

        assertEquals(Optional.of(first), ledger.find(TRANSACTION_REF));
    }

    @Test
    void amount13IsFailedInsufficientFundsAndIsSaved() {
        FakeBankFdResponse response = ledger.save(request(TRANSACTION_REF, 13));

        assertEquals("FAILED", response.status());
        assertEquals("INSUFFICIENT_FUNDS", response.reason());
        assertNull(response.fdAccountNumber());
        assertEquals(Optional.of(response), ledger.find(TRANSACTION_REF));
    }

    @Test
    void amount500ThrowsBankUnavailableAndSavesNothing() {
        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> ledger.save(request(TRANSACTION_REF, 500)));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        assertTrue(ledger.find(TRANSACTION_REF).isEmpty());
    }

    @Test
    void amount999IsSavedAsSuccessBeforeTheSlowAnswer() throws Exception {
        FakeBankLedger slowLedger = new FakeBankLedger(Duration.ofSeconds(1));

        CompletableFuture<FakeBankFdResponse> answer =
                CompletableFuture.supplyAsync(() -> slowLedger.save(request(TRANSACTION_REF, 999)));

        // While the bank is still waiting to answer, the FD is already saved as SUCCESS.
        await().atMost(Duration.ofMillis(500)).until(() -> slowLedger.find(TRANSACTION_REF).isPresent());
        assertFalse(answer.isDone());
        assertEquals("SUCCESS", slowLedger.find(TRANSACTION_REF).get().status());

        // After the delay, the answer arrives with the same saved body.
        assertEquals(slowLedger.find(TRANSACTION_REF).get(), answer.get());
    }

    @Test
    void getTransactionReturnsTheSavedBody() {
        FakeBankFdResponse saved = ledger.save(request(TRANSACTION_REF, 25000));

        assertEquals(saved, ledger.getTransaction(TRANSACTION_REF));
    }

    @Test
    void getTransactionThrowsNotFoundForUnknownTransactionRef() {
        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> ledger.getTransaction("FD000000000000000000"));

        assertEquals(ErrorType.NOT_FOUND, ex.getReasonCode());
    }

    @Test
    void findReturnsEmptyForUnknownTransactionRef() {
        assertTrue(ledger.find("FD000000000000000000").isEmpty());
    }

    @Test
    void eachSuccessGetsAUniqueFdAccountNumber() {
        FakeBankFdResponse first = ledger.save(request("FD000000000000000001", 25000));
        FakeBankFdResponse second = ledger.save(request("FD000000000000000002", 25000));

        assertNotEquals(first.fdAccountNumber(), second.fdAccountNumber());
    }

    private static FakeBankCreateFdRequest request(String transactionRef, int amount) {
        return new FakeBankCreateFdRequest(transactionRef, "CUST-1001", "501234567890", amount, 12);
    }
}
