package com.eightbyte.fd.service;


import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
public class TransactionRefGenerator {

    public String generate(String clientId, String idempotencyKey) {

        String input = clientId + ":" + idempotencyKey;

        UUID uuid = UUID.nameUUIDFromBytes(
                input.getBytes(StandardCharsets.UTF_8)
        );

        String uuidHex = uuid.toString().replace("-", "");

        return "FD" + uuidHex.substring(0, 18);
    }
}