package com.eightbyte.fd.common.exception;

import com.eightbyte.fd.common.enums.ErrorType;

import java.util.List;

public class CommonApiException extends RuntimeException{
    private final ErrorType reasonCode;
    private final String rejectType;
    private final String transactionRef;
    private final List<Object> errors;

    public CommonApiException(
            ErrorType reasonCode,
            String message,
            String rejectType,
            String transactionRef,
            List<Object> errors
    ) {
        super(message);
        this.reasonCode = reasonCode;
        this.rejectType = rejectType;
        this.transactionRef = transactionRef;
        this.errors = errors;
    }

    public ErrorType getReasonCode() {
        return reasonCode;
    }

    public String getRejectType() {
        return rejectType;
    }

    public String getTransactionRef() {
        return transactionRef;
    }

    public List<Object> getErrors() {
        return errors;
    }
}
