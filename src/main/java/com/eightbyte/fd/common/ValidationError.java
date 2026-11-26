package com.eightbyte.fd.common;

// One invalid field in a 400 response, e.g. {"field": "amount", "message": "Amount must be at least 10"}.
// Goes into the "errors" list of ErrorResponse.
public record ValidationError(String field, String message) {}
