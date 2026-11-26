package com.eightbyte.fd.common;

// Masks an account number for responses and logs: only the last 4 digits stay visible.
// Example: 501234567890 -> XXXXXXXX7890
public final class AccountMasker {

    private static final int VISIBLE_DIGITS = 4;

    private AccountMasker() {
    }

    public static String mask(String accountNumber) {
        if (accountNumber == null) {
            return null;
        }
        if (accountNumber.length() <= VISIBLE_DIGITS) {
            // Too short to show the last 4 safely: hide everything.
            return "X".repeat(accountNumber.length());
        }
        int hiddenDigits = accountNumber.length() - VISIBLE_DIGITS;
        return "X".repeat(hiddenDigits) + accountNumber.substring(hiddenDigits);
    }
}
