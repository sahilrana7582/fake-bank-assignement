package com.eightbyte.fd.actuator;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BankCircuitBreakerEndpointTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CircuitBreaker bankCircuitBreaker;

    @AfterEach
    void resetCircuitBreaker() {
        bankCircuitBreaker.reset();
    }

    @Test
    void showsClosedWhenTheBankIsBeingCalled() throws Exception {
        mockMvc.perform(get("/actuator/bankcircuitbreaker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CLOSED"))
                .andExpect(jsonPath("$.failedCalls").value(0));
    }

    @Test
    void showsOpenWhenTheBankIsNotBeingCalled() throws Exception {
        bankCircuitBreaker.transitionToOpenState();

        mockMvc.perform(get("/actuator/bankcircuitbreaker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OPEN"));
    }
}
