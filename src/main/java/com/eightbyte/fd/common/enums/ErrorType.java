
package com.eightbyte.fd.common.enums;

import org.springframework.http.HttpStatus;

public enum ErrorType {

    BANK_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "SOFT"),
    INSUFFICIENT_FUNDS(HttpStatus.OK, "HARD"),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "HARD"),
    REQUEST_TIMEOUT(HttpStatus.ACCEPTED, "SOFT"),
    DUPLICATE_TRANSACTION(HttpStatus.CONFLICT, "SOFT"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "HARD"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "HARD");

    private final HttpStatus httpStatus;
    private final String rejectType;

    ErrorType(HttpStatus httpStatus, String rejectType) {
        this.httpStatus = httpStatus;
        this.rejectType = rejectType;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getRejectType() {
        return rejectType;
    }
}
