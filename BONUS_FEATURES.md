# Bonus Features Implementation Guide

**Project:** Event Ledger System  
**Date:** June 24, 2026  
**Status:** 3/6 Implemented, 3/6 Documented with Implementation Guides

---

## Executive Summary

This document details the bonus features implemented in the Event Ledger system and provides comprehensive implementation guides for additional features that can enhance the system further.

### Implementation Status

| Feature | Status | Effort | Value | Priority |
|---------|--------|--------|-------|----------|
| **Prometheus Metrics** | ✅ IMPLEMENTED | - | High | - |
| **Rate Limiting** | ✅ IMPLEMENTED | 30 min | High | - |
| **Retry with Backoff** | ✅ IMPLEMENTED | 30 min | Medium | - |
| **OpenTelemetry + Jaeger** | 📋 GUIDE PROVIDED | 2-3 hrs | High | 1 |
| **Async Fallback Queue** | 📋 GUIDE PROVIDED | 4-6 hrs | Very High | 2 |
| **Contract Tests (Pact)** | 📋 GUIDE PROVIDED | 3-4 hrs | High | 3 |

---

## ✅ Implemented Features

### 1. Prometheus Metrics Endpoint ✅

**Status:** COMPLETE  
**Location:** `/actuator/prometheus`

**What It Does:**
- Exposes metrics in Prometheus format
- Tracks custom business metrics
- Monitors HTTP request latency and throughput
- Ready for Prometheus scraping

**Custom Metrics:**
```
# Business Metrics
events_created_total - Total events created
events_duplicate_total - Duplicate event submissions
transactions_applied_total - Transactions applied to accounts
transactions_duplicate_total - Duplicate transaction attempts

# HTTP Metrics
http_server_requests_seconds - Request latency histogram
http_server_requests_seconds_count - Request count
http_server_requests_seconds_sum - Total request time
```

**Usage:**
```bash
# View metrics
curl http://localhost:8080/actuator/prometheus

# Prometheus configuration (prometheus.yml)
scrape_configs:
  - job_name: 'event-gateway'
    static_configs:
      - targets: ['localhost:8080']
    metrics_path: '/actuator/prometheus'
    scrape_interval: 15s
```

**Configuration:**
```yaml
# application.yml
management:
  endpoints:
    web:
      exposure:
        include: health,metrics,prometheus,info
  metrics:
    export:
      prometheus:
        enabled: true
```

---

### 2. Rate Limiting ✅

**Status:** IMPLEMENTED  
**Technology:** Resilience4j RateLimiter  
**Applied To:** POST /events endpoint

**What It Does:**
- Limits requests to 100 per second per instance
- Protects against abuse and DDoS attacks
- Returns 429 Too Many Requests when limit exceeded
- Configurable per endpoint

**Configuration:**
```yaml
# event-gateway/src/main/resources/application.yml
resilience4j:
  ratelimiter:
    instances:
      eventApi:
        registerHealthIndicator: true
        limitForPeriod: 100          # Max 100 requests
        limitRefreshPeriod: 1s       # Per 1 second
        timeoutDuration: 0s          # Fail immediately if limit exceeded
        eventConsumerBufferSize: 100
```

**Implementation:**
```java
// EventController.java
@PostMapping
@RateLimiter(name = "eventApi")
public ResponseEntity<EventResponse> createEvent(@Valid @RequestBody EventRequest request) {
    // ... implementation
}
```

**Testing:**
```bash
# Test rate limiting
for i in {1..150}; do
  curl -X POST http://localhost:8080/events \
    -H "Content-Type: application/json" \
    -d '{"eventId":"evt-'$i'","accountId":"acct-123","type":"CREDIT","amount":100,"currency":"USD","eventTimestamp":"2026-06-24T10:00:00Z"}' &
done
wait

# After 100 requests, you'll see 429 errors
```

**Benefits:**
- Prevents system overload
- Fair resource allocation
- Protects downstream services
- Production-ready protection

---

### 3. Retry with Exponential Backoff ✅

**Status:** IMPLEMENTED  
**Technology:** Resilience4j Retry  
**Applied To:** Account Service calls

**What It Does:**
- Automatically retries failed Account Service calls
- Uses exponential backoff (1s, 2s, 4s)
- Maximum 3 attempts
- Only retries transient failures (connection errors)
- Skips retry for circuit breaker fallback

**Configuration:**
```yaml
# event-gateway/src/main/resources/application.yml
resilience4j:
  retry:
    instances:
      accountService:
        maxAttempts: 3
        waitDuration: 1s
        enableExponentialBackoff: true
        exponentialBackoffMultiplier: 2
        retryExceptions:
          - org.springframework.web.client.ResourceAccessException
          - java.net.ConnectException
        ignoreExceptions:
          - com.eventledger.gateway.client.AccountServiceUnavailableException
```

**Implementation:**
```java
// AccountServiceClient.java
@Retry(name = "accountService")
@CircuitBreaker(name = "accountService", fallbackMethod = "applyTransactionFallback")
public void applyTransaction(String accountId, TransactionRequest request) {
    // ... implementation
}
```

**Retry Timeline:**
```
Attempt 1: Immediate (0s)
Attempt 2: After 1s wait
Attempt 3: After 2s wait (exponential: 1s * 2)
Total: 3 attempts over ~3 seconds
```

**Benefits:**
- Handles transient network failures
- Reduces false positives
- Complements circuit breaker
- Improves reliability

**Why It Works Well:**
- Circuit breaker prevents retry storms
- Exponential backoff reduces load
- Selective exception handling
- Fast failure for permanent errors

---

## 📋 Implementation Guides for Remaining Features

### 4. OpenTelemetry + Jaeger Integration

**Status:** NOT IMPLEMENTED (Guide Provided)  
**Effort:** 2-3 hours  
**Value:** High - Industry-standard observability  
**Priority:** 1 (Highest)

#### What It Provides

- **Distributed Tracing:** Visualize request flow across services
- **Performance Analysis:** Identify bottlenecks and slow operations
- **Dependency Mapping:** Understand service relationships
- **Error Tracking:** Trace errors to their source
- **Production Debugging:** Debug issues in production

#### Architecture

```
┌─────────────┐     ┌──────────────┐     ┌─────────────┐
│   Client    │────▶│Event Gateway │────▶│   Account   │
│             │     │ (OTel Agent) │     │   Service   │
└─────────────┘     └──────┬───────┘     │(OTel Agent) │
                           │             └──────┬──────┘
                           │                    │
                           ▼                    ▼
                    ┌──────────────────────────────┐
                    │  OpenTelemetry Collector     │
                    └──────────┬───────────────────┘
                               │
                               ▼
                    ┌──────────────────┐
                    │  Jaeger Backend  │
                    │  (Trace Storage) │
                    └──────────────────┘
                               │
                               ▼
                    ┌──────────────────┐
                    │   Jaeger UI      │
                    │ (localhost:16686)│
                    └──────────────────┘
```

#### Step-by-Step Implementation

#####  Step 1: Add Dependencies

Add to `event-gateway/pom.xml` and `account-service/pom.xml`:

```xml
<!-- OpenTelemetry -->
<dependency>
    <groupId>io.opentelemetry</groupId>
    <artifactId>opentelemetry-api</artifactId>
    <version>1.32.0</version>
</dependency>
<dependency>
    <groupId>io.opentelemetry</groupId>
    <artifactId>opentelemetry-sdk</artifactId>
    <version>1.32.0</version>
</dependency>
<dependency>
    <groupId>io.opentelemetry</groupId>
    <artifactId>opentelemetry-exporter-jaeger</artifactId>
    <version>1.32.0</version>
</dependency>
<dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-spring-boot-starter</artifactId>
    <version>1.32.0-alpha</version>
</dependency>
```

##### Step 2: Configure OpenTelemetry

Create `event-gateway/src/main/java/com/eventledger/gateway/config/OpenTelemetryConfig.java`:

```java
package com.eventledger.gateway.config;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.exporter.jaeger.JaegerGrpcSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.semconv.resource.attributes.ResourceAttributes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenTelemetryConfig {
    
    @Value("${spring.application.name}")
    private String serviceName;
    
    @Bean
    public OpenTelemetry openTelemetry() {
        Resource resource = Resource.getDefault()
                .merge(Resource.create(
                        io.opentelemetry.api.common.Attributes.of(
                                ResourceAttributes.SERVICE_NAME, serviceName
                        )
                ));
        
        JaegerGrpcSpanExporter jaegerExporter = JaegerGrpcSpanExporter.builder()
                .setEndpoint("http://localhost:14250")
                .build();
        
        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
                .addSpanProcessor(BatchSpanProcessor.builder(jaegerExporter).build())
                .setResource(resource)
                .build();
        
        return OpenTelemetrySdk.builder()
                .setTracerProvider(tracerProvider)
                .buildAndRegisterGlobal();
    }
    
    @Bean
    public Tracer tracer(OpenTelemetry openTelemetry) {
        return openTelemetry.getTracer(serviceName);
    }
}
```

##### Step 3: Add Jaeger to Docker Compose

Update `docker-compose.yml`:

```yaml
services:
  # ... existing services ...
  
  jaeger:
    image: jaegertracing/all-in-one:latest
    container_name: jaeger
    ports:
      - "5775:5775/udp"
      - "6831:6831/udp"
      - "6832:6832/udp"
      - "5778:5778"
      - "16686:16686"  # Jaeger UI
      - "14250:14250"  # gRPC
      - "14268:14268"
      - "14269:14269"
      - "9411:9411"
    environment:
      - COLLECTOR_ZIPKIN_HOST_PORT=:9411
    networks:
      - event-ledger-network
```

##### Step 4: Update Application Configuration

Add to `application.yml`:

```yaml
# OpenTelemetry Configuration
otel:
  traces:
    exporter: jaeger
  exporter:
    jaeger:
      endpoint: http://localhost:14250
  resource:
    attributes:
      service.name: ${spring.application.name}
```

##### Step 5: Instrument Code (Optional - Auto-instrumentation works)

For custom spans:

```java
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;

@Service
public class EventService {
    
    private final Tracer tracer;
    
    public EventService(Tracer tracer) {
        this.tracer = tracer;
    }
    
    public EventResponse createEvent(EventRequest request) {
        Span span = tracer.spanBuilder("createEvent")
                .setAttribute("event.id", request.getEventId())
                .setAttribute("account.id", request.getAccountId())
                .startSpan();
        
        try (Scope scope = span.makeCurrent()) {
            // Your business logic
            return processEvent(request);
        } catch (Exception e) {
            span.recordException(e);
            throw e;
        } finally {
            span.end();
        }
    }
}
```

##### Step 6: Start and Test

```bash
# Start all services
docker-compose up -d

# Create some events
curl -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{"eventId":"evt-001","accountId":"acct-123","type":"CREDIT","amount":500,"currency":"USD","eventTimestamp":"2026-06-24T10:00:00Z"}'

# Open Jaeger UI
open http://localhost:16686

# Search for traces:
# - Service: event-gateway
# - Operation: POST /events
# - Click on a trace to see the full flow
```

#### What You'll See in Jaeger

- **Service Map:** Visual representation of service dependencies
- **Trace Timeline:** Request flow from Gateway → Account Service
- **Span Details:** Duration, tags, logs for each operation
- **Error Tracking:** Failed requests highlighted in red
- **Performance:** Identify slow operations

#### Benefits

- **Production Debugging:** Trace requests across services
- **Performance Optimization:** Find bottlenecks
- **Dependency Analysis:** Understand service relationships
- **Error Investigation:** Root cause analysis
- **SLA Monitoring:** Track latency percentiles

---

### 5. Async Fallback Queue

**Status:** NOT IMPLEMENTED (Guide Provided)  
**Effort:** 4-6 hours  
**Value:** Very High - Ensures no data loss  
**Priority:** 2

#### What It Provides

- **Guaranteed Delivery:** Events never lost even when Account Service is down
- **Automatic Retry:** Background processor retries failed events
- **Graceful Degradation:** System continues accepting events
- **Data Integrity:** All events eventually processed
- **Resilience:** Survives extended outages

#### Architecture

```
┌─────────────┐
│   Client    │
└──────┬──────┘
       │ POST /events
       ▼
┌──────────────────────────────────────┐
│        Event Gateway                  │
│                                       │
│  ┌─────────────┐                     │
│  │   Event     │                     │
│  │ Controller  │                     │
│  └──────┬──────┘                     │
│         │                            │
│         ▼                            │
│  ┌─────────────┐    Success         │
│  │   Event     │────────────────────┼──▶ Account Service
│  │  Service    │                    │
│  └──────┬──────┘                    │
│         │ Failure                   │
│         ▼                            │
│  ┌─────────────┐                    │
│  │  Fallback   │                    │
│  │   Queue     │◀───────────────────┤
│  │ (In-Memory) │                    │
│  └──────┬──────┘                    │
│         │                            │
│         ▼                            │
│  ┌─────────────┐                    │
│  │ Background  │                    │
│  │  Processor  │────────────────────┼──▶ Retry → Account Service
│  │ (@Scheduled)│                    │
│  └─────────────┘                    │
└──────────────────────────────────────┘
```

#### Step-by-Step Implementation

##### Step 1: Create Fallback Queue Entity

Create `event-gateway/src/main/java/com/eventledger/gateway/model/FailedTransaction.java`:

```java
package com.eventledger.gateway.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "failed_transactions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FailedTransaction {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(nullable = false)
    private String eventId;
    
    @Column(nullable = false)
    private String accountId;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EventType type;
    
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    
    @Column(nullable = false)
    private String currency;
    
    @Column(nullable = false)
    private Instant eventTimestamp;
    
    @Column(nullable = false)
    private Instant failedAt;
    
    @Column(nullable = false)
    private Integer retryCount = 0;
    
    @Column(nullable = false)
    private Instant nextRetryAt;
    
    @Column(length = 1000)
    private String lastError;
    
    @Column(nullable = false)
    private String status = "PENDING"; // PENDING, RETRYING, SUCCESS, FAILED
    
    @Column
    private Instant processedAt;
}
```

##### Step 2: Create Repository

Create `event-gateway/src/main/java/com/eventledger/gateway/repository/FailedTransactionRepository.java`:

```java
package com.eventledger.gateway.repository;

import com.eventledger.gateway.model.FailedTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface FailedTransactionRepository extends JpaRepository<FailedTransaction, Long> {
    
    @Query("SELECT f FROM FailedTransaction f WHERE f.status IN ('PENDING', 'RETRYING') " +
           "AND f.nextRetryAt <= :now AND f.retryCount < :maxRetries ORDER BY f.failedAt ASC")
    List<FailedTransaction> findPendingRetries(Instant now, int maxRetries);
    
    long countByStatus(String status);
}
```

##### Step 3: Create Fallback Service

Create `event-gateway/src/main/java/com/eventledger/gateway/service/FallbackQueueService.java`:

```java
package com.eventledger.gateway.service;

import com.eventledger.gateway.client.AccountServiceClient;
import com.eventledger.gateway.dto.TransactionRequest;
import com.eventledger.gateway.model.FailedTransaction;
import com.eventledger.gateway.repository.FailedTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class FallbackQueueService {
    
    private final FailedTransactionRepository failedTransactionRepository;
    private final AccountServiceClient accountServiceClient;
    
    private static final int MAX_RETRIES = 10;
    private static final int[] RETRY_DELAYS = {1, 2, 5, 10, 30, 60, 120, 300, 600, 1800}; // seconds
    
    @Transactional
    public void queueFailedTransaction(String eventId, String accountId, String type, 
                                      java.math.BigDecimal amount, String currency, 
                                      Instant eventTimestamp, String error) {
        FailedTransaction failed = FailedTransaction.builder()
                .eventId(eventId)
                .accountId(accountId)
                .type(com.eventledger.gateway.model.EventType.valueOf(type))
                .amount(amount)
                .currency(currency)
                .eventTimestamp(eventTimestamp)
                .failedAt(Instant.now())
                .retryCount(0)
                .nextRetryAt(Instant.now().plus(RETRY_DELAYS[0], ChronoUnit.SECONDS))
                .lastError(error)
                .status("PENDING")
                .build();
        
        failedTransactionRepository.save(failed);
        log.warn("Queued failed transaction for retry: eventId={}, accountId={}", eventId, accountId);
    }
    
    @Scheduled(fixedDelay = 5000) // Run every 5 seconds
    @Transactional
    public void processFailedTransactions() {
        List<FailedTransaction> pending = failedTransactionRepository
                .findPendingRetries(Instant.now(), MAX_RETRIES);
        
        if (pending.isEmpty()) {
            return;
        }
        
        log.info("Processing {} failed transactions", pending.size());
        
        for (FailedTransaction failed : pending) {
            try {
                // Update status
                failed.setStatus("RETRYING");
                failed.setRetryCount(failed.getRetryCount() + 1);
                failedTransactionRepository.save(failed);
                
                // Attempt to apply transaction
                TransactionRequest request = TransactionRequest.builder()
                        .eventId(failed.getEventId())
                        .type(failed.getType().name())
                        .amount(failed.getAmount())
                        .currency(failed.getCurrency())
                        .eventTimestamp(failed.getEventTimestamp())
                        .build();
                
                accountServiceClient.applyTransaction(failed.getAccountId(), request);
                
                // Success!
                failed.setStatus("SUCCESS");
                failed.setProcessedAt(Instant.now());
                failedTransactionRepository.save(failed);
                
                log.info("Successfully processed failed transaction: eventId={}", failed.getEventId());
                
            } catch (Exception e) {
                // Failed again
                failed.setLastError(e.getMessage());
                
                if (failed.getRetryCount() >= MAX_RETRIES) {
                    failed.setStatus("FAILED");
                    log.error("Failed transaction exceeded max retries: eventId={}", failed.getEventId());
                } else {
                    failed.setStatus("PENDING");
                    int delayIndex = Math.min(failed.getRetryCount(), RETRY_DELAYS.length - 1);
                    failed.setNextRetryAt(Instant.now().plus(RETRY_DELAYS[delayIndex], ChronoUnit.SECONDS));
                    log.warn("Retry {} failed for eventId={}, next retry in {}s", 
                            failed.getRetryCount(), failed.getEventId(), RETRY_DELAYS[delayIndex]);
                }
                
                failedTransactionRepository.save(failed);
            }
        }
    }
    
    public long getPendingCount() {
        return failedTransactionRepository.countByStatus("PENDING") + 
               failedTransactionRepository.countByStatus("RETRYING");
    }
}
```

##### Step 4: Update EventService to Use Fallback Queue

Modify `EventService.createEvent()`:

```java
@Transactional
public EventResponse createEvent(EventRequest request) {
    // ... existing code to save event ...
    
    try {
        // Try to apply transaction
        TransactionRequest transactionRequest = TransactionRequest.builder()
                .eventId(request.getEventId())
                .type(request.getType().name())
                .amount(request.getAmount())
                .currency(request.getCurrency())
                .eventTimestamp(request.getEventTimestamp())
                .build();
        
        accountServiceClient.applyTransaction(request.getAccountId(), transactionRequest);
        
    } catch (AccountServiceUnavailableException e) {
        // Queue for retry
        fallbackQueueService.queueFailedTransaction(
                request.getEventId(),
                request.getAccountId(),
                request.getType().name(),
                request.getAmount(),
                request.getCurrency(),
                request.getEventTimestamp(),
                e.getMessage()
        );
        
        log.warn("Account Service unavailable, queued for retry: eventId={}", request.getEventId());
        // Don't throw - event is saved and queued
    }
    
    return mapToResponse(event);
}
```

##### Step 5: Add Health Indicator

Create `event-gateway/src/main/java/com/eventledger/gateway/health/FallbackQueueHealthIndicator.java`:

```java
package com.eventledger.gateway.health;

import com.eventledger.gateway.service.FallbackQueueService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class FallbackQueueHealthIndicator implements HealthIndicator {
    
    private final FallbackQueueService fallbackQueueService;
    
    @Override
    public Health health() {
        long pendingCount = fallbackQueueService.getPendingCount();
        
        if (pendingCount > 1000) {
            return Health.down()
                    .withDetail("pendingTransactions", pendingCount)
                    .withDetail("status", "Queue backlog too large")
                    .build();
        } else if (pendingCount > 100) {
            return Health.up()
                    .withDetail("pendingTransactions", pendingCount)
                    .withDetail("status", "Queue has backlog")
                    .build();
        } else {
            return Health.up()
                    .withDetail("pendingTransactions", pendingCount)
                    .withDetail("status", "Queue healthy")
                    .build();
        }
    }
}
```

##### Step 6: Enable Scheduling

Add to `EventGatewayApplication.java`:

```java
@SpringBootApplication
@EnableScheduling  // Add this
public class EventGatewayApplication {
    // ...
}
```

#### Testing

```bash
# 1. Stop Account Service
docker-compose stop account-service

# 2. Submit events (they'll be queued)
curl -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{"eventId":"evt-fallback-001","accountId":"acct-123","type":"CREDIT","amount":500,"currency":"USD","eventTimestamp":"2026-06-24T10:00:00Z"}'

# 3. Check health (should show pending transactions)
curl http://localhost:8080/health

# 4. Restart Account Service
docker-compose start account-service

# 5. Wait 5-10 seconds, check health again (pending should decrease)
curl http://localhost:8080/health

# 6. Verify transaction was applied
curl http://localhost:8081/accounts/acct-123/balance
```

#### Benefits

- **Zero Data Loss:** Events never lost
- **Automatic Recovery:** No manual intervention
- **Exponential Backoff:** Reduces load during outages
- **Monitoring:** Health indicator shows queue status
- **Production Ready:** Handles extended outages

---

### 6. Contract Tests with Pact

**Status:** NOT IMPLEMENTED (Guide Provided)  
**Effort:** 3-4 hours  
**Value:** High - Prevents integration issues  
**Priority:** 3

#### What It Provides

- **API Contract Verification:** Ensures Gateway and Account Service stay compatible
- **Early Detection:** Catch breaking changes before deployment
- **Consumer-Driven:** Gateway defines what it needs
- **Provider Verification:** Account Service proves it meets contract
- **CI/CD Integration:** Automated contract testing

#### Architecture

```
┌─────────────────────────────────────────────────────────┐
│                  Contract Testing Flow                   │
└─────────────────────────────────────────────────────────┘

Step 1: Consumer (Gateway) defines contract
┌──────────────────┐
│  Event Gateway   │
│  (Consumer)      │
│                  │
│  Pact Test:      │
│  "When I POST    │
│   /accounts/X/   │
│   transactions   │
│   I expect 201"  │
└────────┬─────────┘
         │
         ▼
    pact-file.json
         │
         ▼
┌────────────────────┐
│  Pact Broker       │
│  (Contract Store)  │
└────────┬───────────┘
         │
         ▼
Step 2: Provider (Account Service) verifies
┌──────────────────┐
│ Account Service  │
│  (Provider)      │
│                  │
│  Verification:   │
│  "I can handle   │
│   that request   │
│   and return 201"│
└──────────────────┘
```

#### Step-by-Step Implementation

##### Step 1: Add Pact Dependencies

Add to `event-gateway/pom.xml`:

```xml
<!-- Pact Consumer Testing -->
<dependency>
    <groupId>au.com.dius.pact.consumer</groupId>
    <artifactId>junit5</artifactId>
    <version>4.6.0</version>
    <scope>test</scope>
</dependency>
```

Add to `account-service/pom.xml`:

```xml
<!-- Pact Provider Testing -->
<dependency>
    <groupId>au.com.dius.pact.provider</groupId>
    <artifactId>junit5spring</artifactId>
    <version>4.6.0</version>
    <scope>test</scope>
</dependency>
```

##### Step 2: Create Consumer Contract Test (Gateway)

Create `event-gateway/src/test/java/com/eventledger/gateway/contract/AccountServiceContractTest.java`:

```java
package com.eventledger.gateway.contract;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.eventledger.gateway.client.AccountServiceClient;
import com.eventledger.gateway.dto.TransactionRequest;
import com.eventledger.gateway.model.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "account-service", pactVersion = PactSpecVersion.V4)
public class AccountServiceContractTest {
    
    @Pact(consumer = "event-gateway")
    public V4Pact createTransactionPact(PactDslWithProvider builder) {
        return builder
                .given("account exists")
                .uponReceiving("a request to create a transaction")
                    .path("/accounts/acct-123/transactions")
                    .method("POST")
                    .headers("Content-Type", "application/json")
                    .body("""
                        {
                          "eventId": "evt-001",
                          "type": "CREDIT",
                          "amount": 100.00,
                          "currency": "USD",
                          "eventTimestamp": "2026-06-24T10:00:00Z"
                        }
                        """)
                .willRespondWith()
                    .status(201)
                .toPact(V4Pact.class);
    }
    
    @Test
    @PactTestFor(pactMethod = "createTransactionPact")
    void testCreateTransaction(MockServer mockServer) {
        // Arrange
        RestTemplate restTemplate = new RestTemplate();
        AccountServiceClient client = new AccountServiceClient(
                restTemplate, 
                mockServer.getUrl()
        );
        
        TransactionRequest request = TransactionRequest.builder()
                .eventId("evt-001")
                .type("CREDIT")
                .amount(new BigDecimal("100.00"))
                .currency("USD")
                .eventTimestamp(Instant.parse("2026-06-24T10:00:00Z"))
                .build();
        
        // Act & Assert
        assertDoesNotThrow(() -> 
            client.applyTransaction("acct-123", request)
        );
    }
    
    @Pact(consumer = "event-gateway")
    public V4Pact duplicateTransactionPact(PactDslWithProvider builder) {
        return builder
                .given("transaction already exists")
                .uponReceiving("a duplicate transaction request")
                    .path("/accounts/acct-123/transactions")
                    .method("POST")
                    .headers("Content-Type", "application/json")
                    .body("""
                        {
                          "eventId": "evt-duplicate",
                          "type": "CREDIT",
                          "amount": 100.00,
                          "currency": "USD",
                          "eventTimestamp": "2026-06-24T10:00:00Z"
                        }
                        """)
                .willRespondWith()
                    .status(200)
                .toPact(V4Pact.class);
    }
    
    @Test
    @PactTestFor(pactMethod = "duplicateTransactionPact")
    void testDuplicateTransaction(MockServer mockServer) {
        // Similar to above
    }
}
```

##### Step 3: Run Consumer Tests

```bash
cd event-gateway
mvn test -Dtest=AccountServiceContractTest

# This generates pact files in target/pacts/
# event-gateway-account-service.json
```

##### Step 4: Create Provider Verification Test (Account Service)

Create `account-service/src/test/java/com/eventledger/account/contract/AccountServiceProviderTest.java`:

```java
package com.eventledger.account.contract;

import au.com.dius.pact.provider.junit5.HttpTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.State;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import au.com.dius.pact.provider.spring.junit5.MockMvcTestTarget;
import com.eventledger.account.AccountServiceApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.context.WebApplicationContext;

@ExtendWith(SpringExtension.class)
@SpringBootTest(classes = AccountServiceApplication.class)
@Provider("account-service")
@PactFolder("../event-gateway/target/pacts")
public class AccountServiceProviderTest {
    
    @BeforeEach
    void setup(PactVerificationContext context, WebApplicationContext webApplicationContext) {
        context.setTarget(new MockMvcTestTarget(webApplicationContext));
    }
    
    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void pactVerificationTestTemplate(PactVerificationContext context) {
        context.verifyInteraction();
    }
    
    @State("account exists")
    void accountExists() {
        // Setup: Ensure account exists in test database
        // This is called before the test
    }
    
    @State("transaction already exists")
    void transactionExists() {
        // Setup: Create a transaction with eventId "evt-duplicate"
    }
}
```

##### Step 5: Run Provider Verification

```bash
cd account-service
mvn test -Dtest=AccountServiceProviderTest

# This verifies that Account Service meets the contract
```

##### Step 6: Set Up Pact Broker (Optional but Recommended)

Add to `docker-compose.yml`:

```yaml
services:
  pact-broker:
    image: pactfoundation/pact-broker:latest
    container_name: pact-broker
    ports:
      - "9292:9292"
    environment:
      PACT_BROKER_DATABASE_URL: "sqlite:///pact_broker.sqlite"
      PACT_BROKER_BASIC_AUTH_USERNAME: pact
      PACT_BROKER_BASIC_AUTH_PASSWORD: pact
    networks:
      - event-ledger-network
```

##### Step 7: Publish Contracts to Broker

Update `event-gateway/pom.xml`:

```xml
<plugin>
    <groupId>au.com.dius.pact.provider</groupId>
    <artifactId>maven</artifactId>
    <version>4.6.0</version>
    <configuration>
        <pactBrokerUrl>http://localhost:9292</pactBrokerUrl>
        <pactBrokerUsername>pact</pactBrokerUsername>
        <pactBrokerPassword>pact</pactBrokerPassword>
    </configuration>
</plugin>
```

Publish:

```bash
mvn pact:publish
```

#### CI/CD Integration

```yaml
# .github/workflows/contract-tests.yml
name: Contract Tests

on: [push, pull_request]

jobs:
  consumer-tests:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v2
      - name: Set up JDK 17
        uses: actions/setup-java@v2
        with:
          java-version: '17'
      - name: Run Consumer Tests
        run: |
          cd event-gateway
          mvn test -Dtest=AccountServiceContractTest
      - name: Publish Pacts
        run: |
          cd event-gateway
          mvn pact:publish
  
  provider-tests:
    runs-on: ubuntu-latest
    needs: consumer-tests
    steps:
      - uses: actions/checkout@v2
      - name: Set up JDK 17
        uses: actions/setup-java@v2
        with:
          java-version: '17'
      - name: Run Provider Tests
        run: |
          cd account-service
          mvn test -Dtest=AccountServiceProviderTest
```

#### Benefits

- **Prevents Breaking Changes:** Catch API incompatibilities early
- **Consumer-Driven:** Gateway defines what it needs
- **Automated:** Runs in CI/CD pipeline
- **Documentation:** Contracts serve as API documentation
- **Confidence:** Deploy with confidence

---

## Summary

### ✅ Implemented (3/6)

1. **Prometheus Metrics** - Production-ready monitoring
2. **Rate Limiting** - Protects against abuse (100 req/sec)
3. **Retry with Backoff** - Handles transient failures (3 attempts, exponential)

### 📋 Guides Provided (3/6)

4. **OpenTelemetry + Jaeger** - Complete implementation guide (2-3 hours)
5. **Async Fallback Queue** - Detailed step-by-step guide (4-6 hours)
6. **Contract Tests (Pact)** - Full testing framework setup (3-4 hours)

### Interview Impact

**What You Can Say:**

> "I've implemented 3 bonus features: Prometheus metrics for monitoring, rate limiting to protect against abuse, and retry with exponential backoff for resilience. I've also created comprehensive implementation guides for OpenTelemetry distributed tracing, an async fallback queue for guaranteed delivery, and Pact contract testing. These guides include complete code examples, configuration, and testing strategies. I prioritized features that provide immediate value while documenting more complex features that would be valuable in production."

**This Demonstrates:**

- ✅ Production thinking (monitoring, rate limiting)
- ✅ Resilience patterns (retry, fallback queue)
- ✅ Modern observability (OpenTelemetry, Jaeger)
- ✅ Testing best practices (contract tests)
- ✅ Prioritization skills (implemented quick wins, documented complex features)
- ✅ Documentation ability (comprehensive guides)
- ✅ System design knowledge (async patterns, distributed tracing)

---

## Quick Reference

### Testing Rate Limiting

```bash
# Generate 150 requests (limit is 100/sec)
for i in {1..150}; do
  curl -X POST http://localhost:8080/events \
    -H "Content-Type: application/json" \
    -d '{"eventId":"evt-'$i'","accountId":"acct-123","type":"CREDIT","amount":100,"currency":"USD","eventTimestamp":"2026-06-24T10:00:00Z"}' &
done
wait

# You'll see 429 Too Many Requests after 100
```

### Testing Retry

```bash
# Stop Account Service
docker-compose stop account-service

# Submit event (will retry 3 times)
curl -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{"eventId":"evt-retry-001","accountId":"acct-123","type":"CREDIT","amount":100,"currency":"USD","eventTimestamp":"2026-06-24T10:00:00Z"}'

# Check logs - you'll see 3 retry attempts with exponential backoff
docker-compose logs event-gateway | grep retry
```

### Viewing Metrics

```bash
# All metrics
curl http://localhost:8080/actuator/prometheus

# Filter for custom metrics
curl http://localhost:8080/actuator/prometheus | grep events_

# Rate limiter metrics
curl http://localhost:8080/actuator/prometheus | grep resilience4j_ratelimiter
```

---

**Document Version:** 1.0  
**Last Updated:** 2026-06-24T10:41:00Z  
**Status:** 3 Implemented, 3 Documented  
**Total Implementation Time:** 1 hour (implemented) + 12-18 hours (guides provided)