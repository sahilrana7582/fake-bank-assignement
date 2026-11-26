package com.eightbyte.fd.service;

import com.eightbyte.fd.common.CreateDepositRequest;
import com.eightbyte.fd.common.DepositResponse;
import com.eightbyte.fd.common.ValidationError;
import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.connector.BankConnector;
import com.eightbyte.fd.connector.model.BankCreateFdRequest;
import com.eightbyte.fd.connector.model.BankFdResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DepositServiceTest {

    private static final int MIN_AMOUNT = 10;
    private static final String CLIENT_ID = "novio";
    private static final String IDEMPOTENCY_KEY = "key-123";
    // The ref TransactionRefGenerator gives for novio + key-123 (see TransactionRefGeneratorTest).
    private static final String REF = "FD85aaa07b493936ae88";
    private static final String MASKED_ACCOUNT = "XXXXXXXX7890";

    private static final BankFdResponse BANK_SUCCESS = new BankFdResponse(REF, "SUCCESS", "FD9000001234", null, MASKED_ACCOUNT);
    private static final BankFdResponse BANK_FAILED = new BankFdResponse(REF, "FAILED", null, "INSUFFICIENT_FUNDS", MASKED_ACCOUNT);

    private final BankConnector bankConnector = mock(BankConnector.class);
    private final DepositService depositService =
            new DepositService(bankConnector, new TransactionRefGenerator(), MIN_AMOUNT);

    // ---------- createDeposit ----------

    @Test
    void scenario1_newRequestOpensTheFdAndReturnsSuccess() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.empty());
        when(bankConnector.createFd(any())).thenReturn(BANK_SUCCESS);

        DepositResponse response = depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, validRequest(25000));

        assertEquals(new DepositResponse(REF, "SUCCESS", "FD9000001234", null, MASKED_ACCOUNT), response);
        verify(bankConnector).createFd(new BankCreateFdRequest(REF, "CUST-1001", "501234567890", 25000, 12));
    }

    @Test
    void scenario2_retryFoundByStatusDoesNotCallCreate() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.of(BANK_SUCCESS));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, validRequest(25000));

        assertEquals(new DepositResponse(REF, "SUCCESS", "FD9000001234", null, MASKED_ACCOUNT), response);
        verify(bankConnector, never()).createFd(any());
    }

    @Test
    void scenario3_insufficientFundsIsFailedWithReasonCode() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.empty());
        when(bankConnector.createFd(any())).thenReturn(BANK_FAILED);

        DepositResponse response = depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, validRequest(13));

        assertEquals(new DepositResponse(REF, "FAILED", null, "INSUFFICIENT_FUNDS", MASKED_ACCOUNT), response);
    }

    @Test
    void scenario3_retryOfFailedReturnsTheSameResultWithoutCreate() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.of(BANK_FAILED));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, validRequest(13));

        assertEquals(new DepositResponse(REF, "FAILED", null, "INSUFFICIENT_FUNDS", MASKED_ACCOUNT), response);
        verify(bankConnector, never()).createFd(any());
    }

    @Test
    void scenario4_bankTimeoutIsPendingWithTheTransactionRef() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.empty());
        when(bankConnector.createFd(any())).thenThrow(bankError(ErrorType.REQUEST_TIMEOUT));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, validRequest(999));

        assertEquals(new DepositResponse(REF, "PENDING", null, null, MASKED_ACCOUNT), response);
    }

    @Test
    void scenario6_bankDownOnCreateIsBankUnavailable() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.empty());
        when(bankConnector.createFd(any())).thenThrow(bankError(ErrorType.BANK_UNAVAILABLE));

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, validRequest(500)));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        assertEquals(REF, ex.getTransactionRef());
    }

    @Test
    void bankDownOnStatusCheckNeverCallsCreate() {
        // If we cannot ask the bank first, we must not create blindly.
        when(bankConnector.getTransaction(REF)).thenThrow(bankError(ErrorType.BANK_UNAVAILABLE));

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, validRequest(25000)));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        verify(bankConnector, never()).createFd(any());
    }

    @Test
    void duplicateOnCreateReturnsTheResultTheBankAlreadyHas() {
        // Two requests with the same key at the same time: ours lost the race, the bank answers 409.
        when(bankConnector.getTransaction(REF))
                .thenReturn(Optional.empty())              // 1st call: before our create
                .thenReturn(Optional.of(BANK_SUCCESS));    // 2nd call: after the 409
        when(bankConnector.createFd(any())).thenThrow(bankError(ErrorType.DUPLICATE_TRANSACTION));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, validRequest(25000));

        assertEquals(new DepositResponse(REF, "SUCCESS", "FD9000001234", null, MASKED_ACCOUNT), response);
        verify(bankConnector, times(1)).createFd(any());
    }

    @Test
    void invalidRequestNeverCallsTheBank() {
        assertThrows(CommonApiException.class,
                () -> depositService.createDeposit(CLIENT_ID, IDEMPOTENCY_KEY, request("123", 25000)));

        verifyNoInteractions(bankConnector);
    }

    // ---------- getDeposit ----------

    @Test
    void getDepositReturnsTheBankResult() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.of(BANK_SUCCESS));

        DepositResponse response = depositService.getDeposit(REF);

        // The masked account comes from the bank's record: we store nothing ourselves.
        assertEquals(new DepositResponse(REF, "SUCCESS", "FD9000001234", null, MASKED_ACCOUNT), response);
    }

    @Test
    void getDepositReturnsFailedWithReasonCode() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.of(BANK_FAILED));

        DepositResponse response = depositService.getDeposit(REF);

        assertEquals(new DepositResponse(REF, "FAILED", null, "INSUFFICIENT_FUNDS", MASKED_ACCOUNT), response);
    }

    @Test
    void scenario10_unknownRefIsNotFound() {
        when(bankConnector.getTransaction(REF)).thenReturn(Optional.empty());

        CommonApiException ex = assertThrows(CommonApiException.class, () -> depositService.getDeposit(REF));

        assertEquals(ErrorType.NOT_FOUND, ex.getReasonCode());
        assertEquals(REF, ex.getTransactionRef());
    }

    @Test
    void getDepositBankDownIsBankUnavailable() {
        when(bankConnector.getTransaction(REF)).thenThrow(bankError(ErrorType.BANK_UNAVAILABLE));

        CommonApiException ex = assertThrows(CommonApiException.class, () -> depositService.getDeposit(REF));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
    }

    // ---------- validate ----------

    @Test
    void validRequestPassesValidation() {
        assertDoesNotThrow(() -> depositService.validate(CLIENT_ID, IDEMPOTENCY_KEY, request("501234567890", 25000)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "12345678", "1234567890123456789", "5012345678AB", "5012 3456 7890", "-50123456789"})
    void sourceAccountMustBe9To18Digits(String sourceAccount) {
        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> depositService.validate(CLIENT_ID, IDEMPOTENCY_KEY, request(sourceAccount, 25000)));

        assertEquals(ErrorType.INVALID_REQUEST, ex.getReasonCode());
        assertEquals(List.of(new ValidationError("sourceAccount", "Source account must be 9 to 18 digits")),
                ex.getErrors());
    }

    @ParameterizedTest
    @ValueSource(strings = {"123456789", "123456789012345678"})
    void sourceAccountOf9And18DigitsIsAccepted(String sourceAccount) {
        assertDoesNotThrow(() -> depositService.validate(CLIENT_ID, IDEMPOTENCY_KEY, request(sourceAccount, 25000)));
    }

    @ParameterizedTest
    @ValueSource(ints = {9, 0, -100})
    void amountBelowConfiguredMinimumIsRejected(int amount) {
        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> depositService.validate(CLIENT_ID, IDEMPOTENCY_KEY, request("501234567890", amount)));

        assertEquals(ErrorType.INVALID_REQUEST, ex.getReasonCode());
        assertEquals(List.of(new ValidationError("amount", "Amount must be at least 10")), ex.getErrors());
    }

    @Test
    void amountEqualToMinimumIsAccepted() {
        assertDoesNotThrow(() -> depositService.validate(CLIENT_ID, IDEMPOTENCY_KEY, request("501234567890", MIN_AMOUNT)));
    }

    @Test
    void bothInvalidGiveOneErrorEach() {
        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> depositService.validate(CLIENT_ID, IDEMPOTENCY_KEY, request("123", 5)));

        assertEquals(List.of(
                new ValidationError("sourceAccount", "Source account must be 9 to 18 digits"),
                new ValidationError("amount", "Amount must be at least 10")
        ), ex.getErrors());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void emptyHeadersAreRejected(String emptyValue) {
        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> depositService.validate(emptyValue, emptyValue, validRequest(25000)));

        assertEquals(ErrorType.INVALID_REQUEST, ex.getReasonCode());
        assertEquals(List.of(
                new ValidationError("Idempotency-Key", "Idempotency-Key header is required"),
                new ValidationError("X-Client-Id", "X-Client-Id header is required")
        ), ex.getErrors());
    }

    private static CreateDepositRequest request(String sourceAccount, int amount) {
        return new CreateDepositRequest("CUST-1001", sourceAccount, amount, 12);
    }

    private static CreateDepositRequest validRequest(int amount) {
        return request("501234567890", amount);
    }

    private static CommonApiException bankError(ErrorType errorType) {
        return new CommonApiException(errorType, "bank error", REF, List.of());
    }
}
