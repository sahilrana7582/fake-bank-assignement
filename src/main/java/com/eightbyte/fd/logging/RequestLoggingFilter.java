package com.eightbyte.fd.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Writes exactly one log line per API request: method, path, HTTP status, transactionRef, outcome, time taken.
 * Request and response bodies are never logged, so the source account number can never end up in the log.
 */
@Component
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    // Only our API. The fake bank plays an external system, so its endpoints are not part of our request log.
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long timeMs = (System.nanoTime() - start) / 1_000_000;
            log.info("{} {} status={} transactionRef={} outcome={} timeMs={}",
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    request.getAttribute(RequestLog.TRANSACTION_REF),
                    request.getAttribute(RequestLog.OUTCOME),
                    timeMs);
        }
    }
}
