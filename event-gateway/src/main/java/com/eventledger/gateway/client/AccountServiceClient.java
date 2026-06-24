package com.eventledger.gateway.client;

import com.eventledger.gateway.dto.TransactionRequest;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

@Component
@Slf4j
public class AccountServiceClient {
    
    private final RestTemplate restTemplate;
    private final String accountServiceUrl;
    
    public AccountServiceClient(
            RestTemplate restTemplate,
            @Value("${account-service.url}") String accountServiceUrl) {
        this.restTemplate = restTemplate;
        this.accountServiceUrl = accountServiceUrl;
    }
    
    @Retry(name = "accountService")
    @CircuitBreaker(name = "accountService", fallbackMethod = "applyTransactionFallback")
    public void applyTransaction(String accountId, TransactionRequest request) {
        String url = accountServiceUrl + "/accounts/" + accountId + "/transactions";
        
        // Propagate trace ID via HTTP headers
        HttpHeaders headers = new HttpHeaders();
        String traceId = MDC.get("traceId");
        if (traceId != null) {
            headers.set("X-Trace-Id", traceId);
        }
        
        HttpEntity<TransactionRequest> entity = new HttpEntity<>(request, headers);
        
        log.debug("Calling Account Service: POST {} with traceId: {}", url, traceId);
        
        try {
            ResponseEntity<Void> response = restTemplate.exchange(
                    url,
                    HttpMethod.POST,
                    entity,
                    Void.class
            );
            
            log.debug("Account Service responded with status: {}", response.getStatusCode());
        } catch (Exception e) {
            log.error("Error calling Account Service: {}", e.getMessage());
            throw e;
        }
    }
    
    @SuppressWarnings("unused")
    private void applyTransactionFallback(String accountId, TransactionRequest request, Exception e) {
        String traceId = MDC.get("traceId");
        log.error("Circuit breaker fallback triggered for accountId: {}, traceId: {}, error: {}", 
                accountId, traceId, e.getMessage());
        throw new AccountServiceUnavailableException(
                "Account Service is currently unavailable. Please try again later.", e);
    }
}
