package com.eightbyte.fd.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
public class BankClientConfig {

    // HTTP client for the bank. URL and timeouts come from application.yaml (bank.*).
    @Bean
    public RestClient bankRestClient(
            RestClient.Builder builder,
            @Value("${bank.base-url}") String bankClientBaseUrl,
            @Value("${bank.connect-timeout}") Duration connectTimeout,
            @Value("${bank.read-timeout}") Duration readTimeout
    ) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);

        return builder
                .baseUrl(bankClientBaseUrl)
                .requestFactory(requestFactory)
                .build();
    }
}
