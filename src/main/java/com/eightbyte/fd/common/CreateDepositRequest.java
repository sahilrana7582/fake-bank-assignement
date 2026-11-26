package com.eightbyte.fd.common;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

// Body OUR API RECEIVES on POST /v1/deposits (from the customer app).
// Each field gives at most one error: @Min/@Max skip null values, which @NotNull reports.
public record CreateDepositRequest(

        @NotBlank(message = "Customer reference is required")
        String customerRef,

        // Format (9 to 18 digits) is checked in DepositService.
        @NotNull(message = "Source account is required")
        String sourceAccount,

        // Whole number: decimals are rejected by spring.jackson.deserialization.accept-float-as-int=false.
        // Minimum (deposit.min-amount) is checked in DepositService.
        @NotNull(message = "Amount is required")
        Integer amount,

        @NotNull(message = "Tenure is required")
        @Min(value = 6, message = "Tenure must be between 6 and 60 months")
        @Max(value = 60, message = "Tenure must be between 6 and 60 months")
        Integer tenureMonths
) {}
