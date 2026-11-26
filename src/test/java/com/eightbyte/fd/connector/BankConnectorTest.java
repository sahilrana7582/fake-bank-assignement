package com.eightbyte.fd.connector;

import com.eightbyte.fd.common.enums.ErrorType;
import com.eightbyte.fd.common.exception.CommonApiException;
import com.eightbyte.fd.connector.model.BankCreateFdRequest;
import com.eightbyte.fd.connector.model.BankFdResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

// The bank is replaced by MockRestServiceServer: each test lists exactly which calls the bank must receive,
// and bank.verify() fails if a call was missing. An extra, unexpected call fails the test straight away.
class BankConnectorTest {

    private static final String TRANSACTION_REF = "FD1a2b3c4d5e6f7a8b9c";
    private static final String STATUS_URL = "http://bank.test/transactions/" + TRANSACTION_REF;
    private static final String CREATE_URL = "http://bank.test/fd";

    private MockRestServiceServer bank;
    private BankConnector bankConnector;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://bank.test");
        bank = MockRestServiceServer.bindTo(builder).build();
        bankConnector = new BankConnector(builder.build());
    }

    // ---------- getTransaction ----------

    @Test
    void getTransactionReturnsTheBankAnswerWhenFound() {
        bank.expect(requestTo(STATUS_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234"}
                        """, MediaType.APPLICATION_JSON));

        Optional<BankFdResponse> result = bankConnector.getTransaction(TRANSACTION_REF);

        assertEquals(Optional.of(new BankFdResponse(TRANSACTION_REF, "SUCCESS", "FD9000001234", null)), result);
        bank.verify();
    }

    @Test
    void getTransactionReturnsFailedWithReason() {
        bank.expect(requestTo(STATUS_URL))
                .andRespond(withSuccess("""
                        {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"FAILED","reason":"INSUFFICIENT_FUNDS"}
                        """, MediaType.APPLICATION_JSON));

        Optional<BankFdResponse> result = bankConnector.getTransaction(TRANSACTION_REF);

        assertEquals(Optional.of(new BankFdResponse(TRANSACTION_REF, "FAILED", null, "INSUFFICIENT_FUNDS")), result);
        bank.verify();
    }

    @Test
    void getTransactionReturnsEmptyWhenBankDoesNotKnowTheRef() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withResourceNotFound());

        assertEquals(Optional.empty(), bankConnector.getTransaction(TRANSACTION_REF));
        bank.verify();
    }

    @Test
    void getTransactionBankDownIsBankUnavailableAndNotRetried() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withServiceUnavailable());

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> bankConnector.getTransaction(TRANSACTION_REF));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        assertEquals(TRANSACTION_REF, ex.getTransactionRef());
        bank.verify();
    }

    @Test
    void getTransactionIsRetriedOnceOnConnectionFailure() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withException(new ConnectException("Connection refused")));
        bank.expect(requestTo(STATUS_URL)).andRespond(withSuccess("""
                {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234"}
                """, MediaType.APPLICATION_JSON));

        Optional<BankFdResponse> result = bankConnector.getTransaction(TRANSACTION_REF);

        assertEquals("SUCCESS", result.orElseThrow().status());
        bank.verify();
    }

    @Test
    void getTransactionConnectionFailureTwiceIsBankUnavailable() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withException(new ConnectException("Connection refused")));
        bank.expect(requestTo(STATUS_URL)).andRespond(withException(new ConnectException("Connection refused")));

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> bankConnector.getTransaction(TRANSACTION_REF));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        bank.verify();
    }

    @Test
    void getTransactionReadTimeoutIsBankUnavailableAndNotRetried() {
        bank.expect(requestTo(STATUS_URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

        CommonApiException ex = assertThrows(CommonApiException.class,
                () -> bankConnector.getTransaction(TRANSACTION_REF));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        bank.verify();
    }

    // ---------- createFd ----------

    @Test
    void createFdSendsTheRequestAndReturnsSuccess() {
        bank.expect(requestTo(CREATE_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","customerRef":"CUST-1001",
                         "sourceAccount":"501234567890","amount":25000,"tenureMonths":12}
                        """, JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                        {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"SUCCESS","fdAccountNumber":"FD9000001234"}
                        """, MediaType.APPLICATION_JSON));

        BankFdResponse response = bankConnector.createFd(createRequest());

        assertEquals(new BankFdResponse(TRANSACTION_REF, "SUCCESS", "FD9000001234", null), response);
        bank.verify();
    }

    @Test
    void createFdReturnsFailedWithReason() {
        bank.expect(requestTo(CREATE_URL)).andRespond(withSuccess("""
                {"transactionRef":"FD1a2b3c4d5e6f7a8b9c","status":"FAILED","reason":"INSUFFICIENT_FUNDS"}
                """, MediaType.APPLICATION_JSON));

        BankFdResponse response = bankConnector.createFd(createRequest());

        assertEquals(new BankFdResponse(TRANSACTION_REF, "FAILED", null, "INSUFFICIENT_FUNDS"), response);
        bank.verify();
    }

    @Test
    void createFdDuplicateIsDuplicateTransaction() {
        bank.expect(requestTo(CREATE_URL)).andRespond(withStatus(HttpStatus.CONFLICT));

        CommonApiException ex = assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.DUPLICATE_TRANSACTION, ex.getReasonCode());
        assertEquals(TRANSACTION_REF, ex.getTransactionRef());
        bank.verify();
    }

    @Test
    void createFdBankDownIsBankUnavailable() {
        bank.expect(requestTo(CREATE_URL)).andRespond(withServiceUnavailable());

        CommonApiException ex = assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        bank.verify();
    }

    @Test
    void createFdReadTimeoutIsRequestTimeoutAndNotRetried() {
        bank.expect(requestTo(CREATE_URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

        CommonApiException ex = assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.REQUEST_TIMEOUT, ex.getReasonCode());
        assertEquals(TRANSACTION_REF, ex.getTransactionRef());
        bank.verify();
    }

    @Test
    void createFdIsNeverRetriedEvenOnConnectionFailure() {
        // Exactly ONE call is expected. A retry would be a second call, which fails this test.
        bank.expect(requestTo(CREATE_URL)).andRespond(withException(new ConnectException("Connection refused")));

        CommonApiException ex = assertThrows(CommonApiException.class, () -> bankConnector.createFd(createRequest()));

        assertEquals(ErrorType.BANK_UNAVAILABLE, ex.getReasonCode());
        bank.verify();
    }

    private static BankCreateFdRequest createRequest() {
        return new BankCreateFdRequest(TRANSACTION_REF, "CUST-1001", "501234567890", 25000, 12);
    }
}
