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

class FakeBankServiceTest {

    private static final String TRANSACTION_REF = "FD1a2b3c4d5e6f7a8b9c";

    private final FakeBankService fakeBankService = new FakeBankService(Duration.ZERO);

    @Test
    void saveReturnsSuccessWithFdAccountNumber() {
        FakeBankFdResponse response = fakeBankService.save(request(TRANSACTION_REF, 25000));

        assertEquals(TRANSACTION_REF, response.transactionRef());
        assertEquals("SUCCESS", response.status());
        assertTrue(response.fdAccountNumber().matches("FD\\d{10}"), "unexpected format: " + response.fdAccountNumber());
        assertNull(response.reason());
    }

    @Test
    void saveWithRepeatedTransactionRefThrowsDuplicate() {
        fakeBankService.save(request(TRANSACTION_REF, 25000));

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> fakeBankService.save(request(TRANSACTION_REF, 25000)));

        assertEquals(ErrorType.DUPLICATE_TRANSACTION, ex.getReasonCode());
    }

    @Test
    void repeatedSaveKeepsTheFirstTransaction() {
        FakeBankFdResponse first = fakeBankService.save(request(TRANSACTION_REF, 25000));

        assertThrows(CommonApiException.class, () -> fakeBankService.save(request(TRANSACTION_REF, 25000)));

        assertEquals(Optional.of(first), fakeBankService.find(TRANSACTION_REF));
    }

    @Test
    void amount13IsFailedInsufficientFundsAndIsSaved() {
        FakeBankFdResponse response = fakeBankService.save(request(TRANSACTION_REF, 13));

        assertEquals("FAILED", response.status());
        assertEquals("INSUFFICIENT_FUNDS", response.reason());
        assertNull(response.fdAccountNumber());
        assertEquals(Optional.of(response), fakeBankService.find(TRANSACTION_REF));
    }

    @Test
    void amount500ThrowsBankUnavailableAndSavesNothing() {
        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> fakeBankService.save(request(TRANSACTION_REF, 500)));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        assertTrue(fakeBankService.find(TRANSACTION_REF).isEmpty());
    }

    @Test
    void amount999IsSavedAsSuccessBeforeTheSlowAnswer() throws Exception {
        FakeBankService slowService = new FakeBankService(Duration.ofSeconds(1));

        CompletableFuture<FakeBankFdResponse> answer =
                CompletableFuture.supplyAsync(() -> slowService.save(request(TRANSACTION_REF, 999)));

        // While the bank is still waiting to answer, the FD is already saved as SUCCESS.
        await().atMost(Duration.ofMillis(500)).until(() -> slowService.find(TRANSACTION_REF).isPresent());
        assertFalse(answer.isDone());
        assertEquals("SUCCESS", slowService.find(TRANSACTION_REF).get().status());

        // After the delay, the answer arrives with the same saved body.
        assertEquals(slowService.find(TRANSACTION_REF).get(), answer.get());
    }

    @Test
    void getTransactionReturnsTheSavedBody() {
        FakeBankFdResponse saved = fakeBankService.save(request(TRANSACTION_REF, 25000));

        assertEquals(saved, fakeBankService.getTransaction(TRANSACTION_REF));
    }

    @Test
    void getTransactionThrowsNotFoundForUnknownTransactionRef() {
        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> fakeBankService.getTransaction("FD000000000000000000"));

        assertEquals(ErrorType.NOT_FOUND, ex.getReasonCode());
    }

    @Test
    void findReturnsEmptyForUnknownTransactionRef() {
        assertTrue(fakeBankService.find("FD000000000000000000").isEmpty());
    }

    @Test
    void eachSuccessGetsAUniqueFdAccountNumber() {
        FakeBankFdResponse first = fakeBankService.save(request("FD000000000000000001", 25000));
        FakeBankFdResponse second = fakeBankService.save(request("FD000000000000000002", 25000));

        assertNotEquals(first.fdAccountNumber(), second.fdAccountNumber());
    }

    @Test
    void bankStoresAndReturnsOnlyTheMaskedAccount() {
        FakeBankFdResponse success = fakeBankService.save(request("FD000000000000000003", 25000));
        FakeBankFdResponse failed = fakeBankService.save(request("FD000000000000000004", 13));

        assertEquals("XXXXXXXX7890", success.maskedSourceAccount());
        assertEquals("XXXXXXXX7890", failed.maskedSourceAccount());
        // What the status API returns is the stored record: masked as well.
        assertEquals("XXXXXXXX7890", fakeBankService.getTransaction("FD000000000000000003").maskedSourceAccount());
    }

    private static FakeBankCreateFdRequest request(String transactionRef, int amount) {
        return new FakeBankCreateFdRequest(transactionRef, "CUST-1001", "501234567890", amount, 12);
    }
}
