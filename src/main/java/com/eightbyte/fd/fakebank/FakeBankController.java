package com.eightbyte.fd.fakebank;


import com.eightbyte.fd.common.DepositRequest;
import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.fakebank.model.FakeBankDepositModel;
import com.eightbyte.fd.fakebank.model.FakeBankResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/fake-bank")
public class FakeBankController {

    private final FakeBankLedger fakeBankLedger;

    public FakeBankController(FakeBankLedger fakeBankLedger){
        this.fakeBankLedger = fakeBankLedger;
    }


    @RequestMapping(
            value = "/fd",
            method = RequestMethod.POST,
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<FakeBankResponse> createBankFd(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-Client-Id") String clientId,
            @RequestBody DepositRequest depositRequest
    ){
        if(idempotencyKey == null || idempotencyKey.isBlank() || clientId == null || clientId.isBlank()){
            throw new CommonApiException(
                    ErrorType.INVALID_REQUEST,
                    "Required headers are not provided",
                    "SOFT",
                    "",
                    List.of()
            );
        }

        return ResponseEntity.ok(new FakeBankResponse());
    }
}
