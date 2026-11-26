package com.eightbyte.fd.logging;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

// Lets the controller and the error handler tell RequestLoggingFilter what to log for the current request.
public final class RequestLog {

    static final String TRANSACTION_REF = RequestLog.class.getName() + ".transactionRef";
    static final String OUTCOME = RequestLog.class.getName() + ".outcome";

    private RequestLog() {
    }

    /**
     * @param transactionRef the bank transactionRef, or null if not known (e.g. invalid input)
     * @param outcome        SUCCESS / FAILED / PENDING, or the error reasonCode (e.g. BANK_UNAVAILABLE)
     */
    public static void record(String transactionRef, String outcome) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null) {
            request.setAttribute(TRANSACTION_REF, transactionRef, RequestAttributes.SCOPE_REQUEST);
            request.setAttribute(OUTCOME, outcome, RequestAttributes.SCOPE_REQUEST);
        }
    }
}
