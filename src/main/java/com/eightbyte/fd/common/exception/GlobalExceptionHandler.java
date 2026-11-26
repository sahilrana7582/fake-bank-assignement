package com.eightbyte.fd.common.exception;
import com.eightbyte.fd.common.ErrorResponse;
import com.eightbyte.fd.common.enums.ErrorType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(CommonApiException.class)
    public ResponseEntity<ErrorResponse> handleCommonApiException(
            CommonApiException ex
    ) {
        ErrorResponse response = new ErrorResponse(
                ex.getReasonCode().name(),
                ex.getMessage(),
                ex.getReasonCode().getRejectType(),
                ex.getTransactionRef(),
                ex.getErrors()
        );

        HttpStatus status = ex.getReasonCode().getHttpStatus();

        return ResponseEntity.status(status).body(response);
    }
}
