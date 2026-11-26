package com.eightbyte.fd.common.exception;

import com.eightbyte.fd.common.ErrorResponse;
import com.eightbyte.fd.common.ValidationError;
import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.logging.RequestLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.ArrayList;
import java.util.List;

// Turns every error into the same ErrorResponse shape.
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // Errors we raise ourselves (service, connector, fake bank).
    @ExceptionHandler(CommonApiException.class)
    public ResponseEntity<ErrorResponse> handleCommonApiException(CommonApiException ex) {
        return error(ex.getReasonCode(), ex.getReasonCode().getHttpStatus(), ex.getMessage(),
                ex.getTransactionRef(), ex.getErrors());
    }

    // Body fails the annotations on CreateDepositRequest (@NotBlank, @NotNull, @Min, @Max).
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleInvalidBody(MethodArgumentNotValidException ex) {
        List<Object> errors = new ArrayList<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.add(new ValidationError(fieldError.getField(), fieldError.getDefaultMessage()));
        }
        return badRequest(errors);
    }

    // Idempotency-Key or X-Client-Id header not sent.
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorResponse> handleMissingHeader(MissingRequestHeaderException ex) {
        String header = ex.getHeaderName();
        return badRequest(List.of(new ValidationError(header, header + " header is required")));
    }

    // Body is not valid JSON, or a value has the wrong type (e.g. amount 25000.5 is not a whole number).
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody() {
        return error(ErrorType.INVALID_REQUEST, HttpStatus.BAD_REQUEST,
                "Request body is not valid JSON or has a value of the wrong type", null, List.of());
    }

    // Anything else. Spring's own web errors (unknown URL, wrong HTTP method, wrong content type)
    // keep their status; a real surprise becomes 500.
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) {
        if (ex instanceof org.springframework.web.ErrorResponse springError) {
            HttpStatusCode status = springError.getStatusCode();
            ErrorType errorType = status.value() == 404 ? ErrorType.NOT_FOUND : ErrorType.INVALID_REQUEST;
            return error(errorType, status, springError.getBody().getDetail(), null, List.of());
        }

        log.error("Unexpected error", ex);
        return error(ErrorType.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR,
                "Unexpected error, please try again", null, List.of());
    }

    private static ResponseEntity<ErrorResponse> badRequest(List<Object> errors) {
        return error(ErrorType.INVALID_REQUEST, HttpStatus.BAD_REQUEST, "Request is invalid", null, errors);
    }

    private static ResponseEntity<ErrorResponse> error(ErrorType errorType, HttpStatusCode status, String message,
                                                       String transactionRef, List<Object> errors) {
        RequestLog.record(transactionRef, errorType.name());

        ErrorResponse body = new ErrorResponse(
                errorType.name(),
                message,
                errorType.getRejectType(),
                transactionRef,
                errors
        );
        return ResponseEntity.status(status).body(body);
    }
}
