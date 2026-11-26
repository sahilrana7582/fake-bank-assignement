package com.eightbyte.fd.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AccountMaskerTest {

    @Test
    void keepsOnlyTheLastFourDigits() {
        // The example from the PDF.
        assertEquals("XXXXXXXX7890", AccountMasker.mask("501234567890"));
    }

    @Test
    void worksForShortestAndLongestValidAccounts() {
        assertEquals("XXXXX6789", AccountMasker.mask("123456789"));                   // 9 digits
        assertEquals("XXXXXXXXXXXXXX5678", AccountMasker.mask("123456789012345678"));  // 18 digits
    }

    @Test
    void hidesEverythingWhenFourDigitsOrFewer() {
        assertEquals("XXXX", AccountMasker.mask("1234"));
        assertEquals("XX", AccountMasker.mask("12"));
        assertEquals("", AccountMasker.mask(""));
    }

    @Test
    void nullStaysNull() {
        assertNull(AccountMasker.mask(null));
    }
}
