
package com.eightbyte.fd.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
public class BankClientConfig {

    @Value("${bank.base-url}")
    private String bankClientBaseUrl;

    @Value("${bank.connect-timeout:1s}")
    private Duration connectTimeout;

    @Value("${bank.read-timeout:2s}")
    private Duration readTimeout;

    @Bean
    public RestClient bankRestClient(RestClient.Builder builder) {

        SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory();

        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);

        return builder
                .baseUrl(bankClientBaseUrl)
                .requestFactory(requestFactory)
                .build();
    }
}
