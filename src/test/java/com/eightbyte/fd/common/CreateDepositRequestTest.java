package com.eightbyte.fd.common;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Uses the app's real Validator and JSON mapper, so the rules and the application.yaml settings are both checked.
@SpringBootTest
class CreateDepositRequestTest {

    @Autowired
    private Validator validator;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void validRequestHasNoErrors() {
        assertTrue(errorsOf(request("CUST-1001", "501234567890", 25000, 12)).isEmpty());
    }

    @Test
    void missingFieldsGiveOneErrorEach() {
        Map<String, String> errors = errorsOf(request(null, null, null, null));

        assertEquals(Map.of(
                "customerRef", "Customer reference is required",
                "sourceAccount", "Source account is required",
                "amount", "Amount is required",
                "tenureMonths", "Tenure is required"
        ), errors);
    }

    @Test
    void blankCustomerRefIsRejected() {
        assertEquals(Map.of("customerRef", "Customer reference is required"),
                errorsOf(request("   ", "501234567890", 25000, 12)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "12345678", "1234567890123456789", "5012345678AB", "5012 3456 7890"})
    void sourceAccountMustBe9To18Digits(String sourceAccount) {
        assertEquals(Map.of("sourceAccount", "Source account must be 9 to 18 digits"),
                errorsOf(request("CUST-1001", sourceAccount, 25000, 12)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"123456789", "123456789012345678"})
    void sourceAccountOf9And18DigitsIsAccepted(String sourceAccount) {
        assertTrue(errorsOf(request("CUST-1001", sourceAccount, 25000, 12)).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 5, 61})
    void tenureOutside6To60IsRejected(int tenureMonths) {
        assertEquals(Map.of("tenureMonths", "Tenure must be between 6 and 60 months"),
                errorsOf(request("CUST-1001", "501234567890", 25000, tenureMonths)));
    }

    @ParameterizedTest
    @ValueSource(ints = {6, 60})
    void tenureOf6And60IsAccepted(int tenureMonths) {
        assertTrue(errorsOf(request("CUST-1001", "501234567890", 25000, tenureMonths)).isEmpty());
    }

    @Test
    void wholeNumberAmountIsReadFromJson() {
        CreateDepositRequest request = objectMapper.readValue(json("25000"), CreateDepositRequest.class);

        assertEquals(25000, request.amount());
    }

    @Test
    void decimalAmountIsRejectedInsteadOfCutToAWholeNumber() {
        assertThrows(JacksonException.class, () -> objectMapper.readValue(json("25000.5"), CreateDepositRequest.class));
    }

    private static CreateDepositRequest request(String customerRef, String sourceAccount, Integer amount, Integer tenureMonths) {
        return new CreateDepositRequest(customerRef, sourceAccount, amount, tenureMonths);
    }

    private static String json(String amount) {
        return """
                {"customerRef": "CUST-1001", "sourceAccount": "501234567890", "amount": %s, "tenureMonths": 12}
                """.formatted(amount);
    }

    // field -> message. Collectors.toMap fails on a repeated field, so this also proves "one error per field".
    private Map<String, String> errorsOf(CreateDepositRequest request) {
        return validator.validate(request).stream()
                .collect(Collectors.toMap(v -> v.getPropertyPath().toString(), ConstraintViolation::getMessage));
    }
}
