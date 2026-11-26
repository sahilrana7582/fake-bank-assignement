package com.eightbyte.fd.fakebank;

import com.eightbyte.fd.common.AccountMasker;
import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.fakebank.model.FakeBankCreateFdRequest;
import com.eightbyte.fd.fakebank.model.FakeBankFdResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class FakeBankService {

    // Test amounts from the assignment that change how the fake bank behaves.
    private static final Integer INSUFFICIENT_FUNDS_AMOUNT = 13;
    private static final Integer BANK_DOWN_AMOUNT = 500;
    private static final Integer SLOW_RESPONSE_AMOUNT = 999;

    // How long the slow amount waits before answering (fake-bank.slow-response-delay).
    private final Duration slowResponseDelay;

    // transactionRef -> the response the bank returned for it.
    // The status API must return this same body again, so this is all we need to keep.
    private final ConcurrentHashMap<String, FakeBankFdResponse> transactions = new ConcurrentHashMap<>();

    // Source of FD account numbers. AtomicLong so concurrent requests never get the same number.
    private final AtomicLong fdAccountSequence = new AtomicLong(9_000_001_000L);

    public FakeBankService(@Value("${fake-bank.slow-response-delay}") Duration slowResponseDelay) {
        this.slowResponseDelay = slowResponseDelay;
    }

    /**
     * Processes a create-FD request and saves the result.
     * putIfAbsent checks and saves in one atomic step, so two requests with the same
     * transactionRef arriving at the same time can never both be saved.
     *
     * @return the saved response (SUCCESS or FAILED)
     * @throws CommonApiException BANK_UNAVAILABLE for the bank-down amount (nothing is saved),
     *                            DUPLICATE_TRANSACTION if the transactionRef was already processed (nothing is changed)
     */
    public FakeBankFdResponse save(FakeBankCreateFdRequest request) {
        FakeBankFdResponse response = validateTransaction(request);

        if (transactions.putIfAbsent(request.transactionRef(), response) != null) {
            throw new CommonApiException(
                    ErrorType.DUPLICATE_TRANSACTION,
                    "Transaction already processed",
                    request.transactionRef(),
                    List.of()
            );
        }

        // Slow bank: the FD is already saved above, only the answer is late.
        // So even if the caller times out, the status API will find it as SUCCESS.
        if (SLOW_RESPONSE_AMOUNT.equals(request.amount())) {
            waitBeforeAnswering();
        }

        return response;
    }

    /**
     * Looks up a processed transaction by its transactionRef.
     *
     * @return the saved response, or empty if this transactionRef was never processed
     */
    public Optional<FakeBankFdResponse> find(String transactionRef) {
        return Optional.ofNullable(transactions.get(transactionRef));
    }

    /**
     * Status check: returns the same body the create returned (SUCCESS or FAILED).
     *
     * @throws CommonApiException NOT_FOUND if this transactionRef was never processed
     */
    public FakeBankFdResponse getTransaction(String transactionRef) {
        return find(transactionRef).orElseThrow(() -> new CommonApiException(
                ErrorType.NOT_FOUND,
                "Transaction not found",
                transactionRef,
                List.of()
        ));
    }

    /**
     * Applies the test amounts and builds the response body.
     */
    private FakeBankFdResponse validateTransaction(FakeBankCreateFdRequest request) {

        // Bank is down: answer 503 and record nothing.
        if (BANK_DOWN_AMOUNT.equals(request.amount())) {
            throw new CommonApiException(
                    ErrorType.BANK_UNAVAILABLE,
                    "Bank system is unavailable",
                    request.transactionRef(),
                    List.of()
            );
        }

        // Mask before saving: the bank never keeps the full account number.
        String maskedSourceAccount = AccountMasker.mask(request.sourceAccount());

        // Business rejection: still a 200 response, and it is saved so the status API can find it.
        if (INSUFFICIENT_FUNDS_AMOUNT.equals(request.amount())) {
            return new FakeBankFdResponse(
                    request.transactionRef(), "FAILED", null, "INSUFFICIENT_FUNDS", maskedSourceAccount);
        }

        return new FakeBankFdResponse(
                request.transactionRef(), "SUCCESS", nextFdAccountNumber(), null, maskedSourceAccount);
    }

    /**
     * @return a new, unique FD account number, e.g. FD9000001001
     */
    private String nextFdAccountNumber() {
        return "FD" + fdAccountSequence.incrementAndGet();
    }

    private void waitBeforeAnswering() {
        try {
            Thread.sleep(slowResponseDelay);
        } catch (InterruptedException e) {
            // Keep the interrupt flag so the server can still stop this thread.
            Thread.currentThread().interrupt();
        }
    }
}
