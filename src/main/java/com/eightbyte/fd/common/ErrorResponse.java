package com.eightbyte.fd.common;
import java.util.List;

public record ErrorResponse(
        String reasonCode,
        String message,
        String rejectType,
        String transactionRef,
        List<Object> errors
) {}