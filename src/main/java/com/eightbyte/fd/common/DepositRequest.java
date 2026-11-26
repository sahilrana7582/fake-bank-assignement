package com.eightbyte.fd.common;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record DepositRequest(

        @NotBlank(message = "Customer reference is required")
        String customerRef,

        @NotBlank(message = "Source account is required")
        String sourceAccount,

        @NotNull(message = "Amount is required")
        Integer amount,

        @NotNull(message = "Tenure is required")
        Integer tenureMonths
) {}