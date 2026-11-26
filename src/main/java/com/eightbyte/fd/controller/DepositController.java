package com.eightbyte.fd.controller;

import com.eightbyte.fd.common.CreateDepositRequest;
import com.eightbyte.fd.common.DepositResponse;
import com.eightbyte.fd.logging.RequestLog;
import com.eightbyte.fd.service.DepositService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/deposits")
public class DepositController {

    private final DepositService depositService;

    public DepositController(DepositService depositService) {
        this.depositService = depositService;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DepositResponse> createDeposit(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-Client-Id") String clientId,
            @Valid @RequestBody CreateDepositRequest request
    ) {
        DepositResponse response = depositService.createDeposit(clientId, idempotencyKey, request);
        RequestLog.record(response.transactionRef(), response.status());

        // PENDING: the bank did not answer in time, the caller checks again later -> 202 Accepted.
        HttpStatus status = "PENDING".equals(response.status()) ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping("/{transactionRef}")
    public ResponseEntity<DepositResponse> getDeposit(@PathVariable String transactionRef) {
        DepositResponse response = depositService.getDeposit(transactionRef);
        RequestLog.record(response.transactionRef(), response.status());
        return ResponseEntity.ok(response);
    }
}
