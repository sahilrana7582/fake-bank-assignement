package com.eightbyte.fd.service;

import com.eightbyte.fd.common.AccountMasker;
import com.eightbyte.fd.common.CreateDepositRequest;
import com.eightbyte.fd.common.DepositResponse;
import com.eightbyte.fd.common.ValidationError;
import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.connector.BankConnector;
import com.eightbyte.fd.connector.model.BankCreateFdRequest;
import com.eightbyte.fd.connector.model.BankFdResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class DepositService {

    // Source account: 9 to 18 digits, nothing else.
    private static final Pattern SOURCE_ACCOUNT_FORMAT = Pattern.compile("[0-9]{9,18}");

    private static final String PENDING = "PENDING";

    private final BankConnector bankConnector;
    private final TransactionRefGenerator transactionRefGenerator;

    // Smallest amount a customer may deposit (deposit.min-amount in application.yaml).
    private final int minAmount;

    public DepositService(BankConnector bankConnector,
                          TransactionRefGenerator transactionRefGenerator,
                          @Value("${deposit.min-amount}") int minAmount) {
        this.bankConnector = bankConnector;
        this.transactionRefGenerator = transactionRefGenerator;
        this.minAmount = minAmount;
    }

    /**
     * Opens an FD safely. The same clientId + idempotencyKey always gives the same bank transactionRef,
     * and we always ask the bank first, so a retry never opens a second FD.
     *
     * @return SUCCESS or FAILED (the bank's answer), or PENDING if the bank did not answer in time
     * @throws CommonApiException INVALID_REQUEST (400) or BANK_UNAVAILABLE (503)
     */
    public DepositResponse createDeposit(String clientId, String idempotencyKey, CreateDepositRequest request) {
        validate(clientId, idempotencyKey, request);

        String transactionRef = transactionRefGenerator.generate(clientId, idempotencyKey);
        String maskedSourceAccount = AccountMasker.mask(request.sourceAccount());

        // 1. Ask the bank first. If it already knows this transactionRef (a retry), return that result.
        Optional<BankFdResponse> existing = bankConnector.getTransaction(transactionRef);
        if (existing.isPresent()) {
            return toDepositResponse(existing.get(), maskedSourceAccount);
        }

        // 2. Not found: open the FD. This call is never retried.
        BankCreateFdRequest createRequest = new BankCreateFdRequest(
                transactionRef,
                request.customerRef(),
                request.sourceAccount(),
                request.amount(),
                request.tenureMonths()
        );

        try {
            return toDepositResponse(bankConnector.createFd(createRequest), maskedSourceAccount);
        } catch (CommonApiException e) {
            if (e.getReasonCode() == ErrorType.DUPLICATE_TRANSACTION) {
                // Another request with the same key opened it between our check and our create: return its result.
                return bankConnector.getTransaction(transactionRef)
                        .map(found -> toDepositResponse(found, maskedSourceAccount))
                        .orElse(pending(transactionRef, maskedSourceAccount));
            }
            if (e.getReasonCode() == ErrorType.REQUEST_TIMEOUT) {
                // The bank may still have opened the FD. The caller checks again later with the same key or ref.
                return pending(transactionRef, maskedSourceAccount);
            }
            throw e; // BANK_UNAVAILABLE -> 503
        }
    }

    /**
     * Status of a deposit, asked straight from the bank (GET /v1/deposits/{transactionRef}).
     * maskedSourceAccount is null: the bank's status answer does not include the account, and we store nothing.
     *
     * @throws CommonApiException NOT_FOUND (404) if the bank does not know this transactionRef,
     *                            BANK_UNAVAILABLE (503) if the bank cannot be asked
     */
    public DepositResponse getDeposit(String transactionRef) {
        return bankConnector.getTransaction(transactionRef)
                .map(found -> toDepositResponse(found, null))
                .orElseThrow(() -> new CommonApiException(
                        ErrorType.NOT_FOUND,
                        "Transaction not found",
                        transactionRef,
                        List.of()
                ));
    }

    /**
     * Checks the rules the request annotations cannot: headers sent but empty, source account format,
     * and the configured minimum amount. A missing header or field is already rejected before we get here.
     *
     * @throws CommonApiException INVALID_REQUEST with one error per invalid field
     */
    void validate(String clientId, String idempotencyKey, CreateDepositRequest request) {
        List<Object> errors = new ArrayList<>();

        if (isBlank(idempotencyKey)) {
            errors.add(new ValidationError("Idempotency-Key", "Idempotency-Key header is required"));
        }

        if (isBlank(clientId)) {
            errors.add(new ValidationError("X-Client-Id", "X-Client-Id header is required"));
        }

        if (!SOURCE_ACCOUNT_FORMAT.matcher(request.sourceAccount()).matches()) {
            errors.add(new ValidationError("sourceAccount", "Source account must be 9 to 18 digits"));
        }

        if (request.amount() < minAmount) {
            errors.add(new ValidationError("amount", "Amount must be at least " + minAmount));
        }

        if (!errors.isEmpty()) {
            throw new CommonApiException(ErrorType.INVALID_REQUEST, "Request is invalid", null, errors);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static DepositResponse toDepositResponse(BankFdResponse bankResponse, String maskedSourceAccount) {
        return new DepositResponse(
                bankResponse.transactionRef(),
                bankResponse.status(),
                bankResponse.fdAccountNumber(),
                bankResponse.reason(),
                maskedSourceAccount
        );
    }

    private static DepositResponse pending(String transactionRef, String maskedSourceAccount) {
        return new DepositResponse(transactionRef, PENDING, null, null, maskedSourceAccount);
    }
}
