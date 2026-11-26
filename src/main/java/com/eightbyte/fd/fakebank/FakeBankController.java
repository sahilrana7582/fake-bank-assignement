package com.eightbyte.fd.fakebank;

import com.eightbyte.fd.fakebank.model.FakeBankCreateFdRequest;
import com.eightbyte.fd.fakebank.model.FakeBankFdResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/fake-bank")
public class FakeBankController {

    private final FakeBankLedger fakeBankLedger;

    public FakeBankController(FakeBankLedger fakeBankLedger) {
        this.fakeBankLedger = fakeBankLedger;
    }

    @PostMapping(value = "/fd", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<FakeBankFdResponse> createBankFd(@RequestBody FakeBankCreateFdRequest request) {
        return ResponseEntity.ok(fakeBankLedger.save(request));
    }

    @GetMapping("/transactions/{transactionRef}")
    public ResponseEntity<FakeBankFdResponse> getTransaction(@PathVariable String transactionRef) {
        return ResponseEntity.ok(fakeBankLedger.getTransaction(transactionRef));
    }
}
