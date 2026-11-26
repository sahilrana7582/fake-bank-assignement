package com.eightbyte.fd.fakebank;

import com.eightbyte.fd.fakebank.model.FakeBankDepositModel;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

@Component
public class FakeBankLedger {
    private ConcurrentHashMap<String, FakeBankDepositModel> depositManager;
    private ConcurrentHashMap<String, String> auditManager;


    public boolean checkFdProcessed(String key){
        return this.auditManager.containsKey(key);
    }


    public FakeBankDepositModel getDeposit(String transactionRef){
        return this.depositManager.get(transactionRef);
    }
}
