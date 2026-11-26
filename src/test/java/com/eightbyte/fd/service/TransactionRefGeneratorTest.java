package com.eightbyte.fd.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransactionRefGeneratorTest {

    private final TransactionRefGenerator generator = new TransactionRefGenerator();

    @Test
    void sameClientAndKeyAlwaysGiveTheSameRef() {
        String first = generator.generate("novio", "key-123");
        String second = generator.generate("novio", "key-123");

        assertEquals(first, second);
    }

    @Test
    void matchesKnownValue() {
        // Calculated independently: MD5("novio:key-123") with the UUID v3 version/variant bits,
        // then "FD" + the first 18 hex characters.
        assertEquals("FD85aaa07b493936ae88", generator.generate("novio", "key-123"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"k", "key-123", "a-very-long-idempotency-key-0123456789-0123456789-0123456789", "ключ-é"})
    void refIsAlwaysFdFollowedBy18HexCharacters(String idempotencyKey) {
        String ref = generator.generate("novio", idempotencyKey);

        assertEquals(20, ref.length());
        assertTrue(ref.matches("FD[0-9a-f]{18}"), "unexpected format: " + ref);
    }

    @Test
    void differentKeyGivesDifferentRef() {
        assertNotEquals(generator.generate("novio", "key-123"), generator.generate("novio", "key-124"));
    }

    @Test
    void differentClientGivesDifferentRef() {
        assertNotEquals(generator.generate("novio", "key-123"), generator.generate("other-client", "key-123"));
    }
}
