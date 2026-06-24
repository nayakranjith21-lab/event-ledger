# Event Ledger System

A distributed event processing system composed of two microservices that handle financial transaction events with built-in observability, resiliency, and production-ready features.

## Architecture Overview

The system consists of two independently deployable microservices:

```
┌──────────────────────┐
│  Event Gateway API    │  (Port 8080)
│  (public-facing)      │
└──────┬───────────────┘
       │ REST (sync)
       │ Circuit Breaker
       │ Trace Propagation
       ▼
┌──────────────────────┐
│  Account Service      │  (Port 8081)
│  (internal)           │
└──────────────────────┘
```

### Event Gateway API
- **Purpose**: Public-facing API for event ingestion
- **Port**: 8080
- **Database**: H2 in-memory (independent)
- **Key Features**:
  - Event validation and storage
  - Idempotency enforcement
  - Circuit breaker for Account Service calls
  - Distributed tracing
  - Structured JSON logging
  - Prometheus metrics

### Account Service
- **Purpose**: Internal service for account state management
- **Port**: 8081
- **Database**: H2 in-memory (independent)
- **Key Features**:
  - Transaction processing
  - Balance calculation
  - Idempotency handling
  - Distributed tracing
  - Structured JSON logging
  - Prometheus metrics

## Key Features

### 1. **Idempotency**
Both services handle duplicate submissions gracefully:
- Events with the same `eventId` are only processed once
- Duplicate submissions return the original event/transaction
- Database unique constraints ensure data integrity

### 2. **Out-of-Order Event Handling**
- Events are stored with their original `eventTimestamp`
- Event listings are always ordered by `eventTimestamp` (chronological order)
- Balance calculations are correct regardless of arrival order

### 3. **Distributed Tracing**
- Trace IDs are generated at the Gateway for each request
- Trace IDs propagate to Account Service via `X-Trace-Id` HTTP header
- All logs include trace IDs for request correlation
- Trace IDs are returned in response headers

### 4. **Observability**

#### Structured Logging
- JSON-formatted logs with Logstash encoder
- Includes: timestamp, level, service name, trace ID, message
- MDC context for account ID and event ID

#### Health Checks
- `GET /health` on both services
- Returns service status and database connectivity
- Used by Docker health checks

#### Metrics
- Custom metrics: `events.created`, `events.duplicate`, `transactions.applied`, `transactions.duplicate`
- HTTP request metrics with latency histograms
- Prometheus endpoint: `/actuator/prometheus`

### 5. **Resiliency - Circuit Breaker**

The Gateway implements a **Circuit Breaker** pattern for calls to Account Service using Resilience4j:

**Configuration**:
- Sliding window size: 10 requests
- Failure rate threshold: 50%
- Wait duration in open state: 10 seconds
- Minimum calls before evaluation: 5

**Behavior**:
- **CLOSED**: Normal operation, requests pass through
- **OPEN**: After 50% failures, circuit opens, requests fail fast
- **HALF_OPEN**: After 10s, allows test requests to check if service recovered

**Graceful Degradation**:
- When Account Service is unavailable:
  - `POST /events` returns `503 Service Unavailable` with clear error message
  - Events are still saved in Gateway database
  - `GET /events/{id}` and `GET /events?account=...` continue to work
  - Balance queries return appropriate error

### 6. **Production-Ready Code**
- Input validation with meaningful error messages
- Global exception handling
- Proper HTTP status codes
- Transaction management
- Database indexing for performance
- Docker containerization
- Comprehensive test coverage

## Prerequisites

- Java 17 or higher
- Docker and Docker Compose (optional for containerized deployment)

**Note:** Maven is NOT required! Both services include Maven Wrapper (`mvnw`/`mvnw.cmd`) which will automatically download Maven if needed.

## Setup Instructions

### Option 1: Using Docker Compose (Recommended)

1. **Clone the repository**
```bash
git clone <repository-url>
cd event-ledger
```

2. **Start both services**
```bash
docker-compose up --build
```

This will:
- Build both services
- Start Event Gateway on port 8080
- Start Account Service on port 8081
- Set up networking between services

3. **Verify services are running**
```bash
curl http://localhost:8080/health
curl http://localhost:8081/health
```

### Option 2: Manual Setup

#### Start Account Service
```bash
cd account-service
# Windows
mvnw.cmd clean install
mvnw.cmd spring-boot:run

# Linux/Mac
./mvnw clean install
./mvnw spring-boot:run
```

#### Start Event Gateway (in a new terminal)
```bash
cd event-gateway
# Windows
mvnw.cmd clean install
mvnw.cmd spring-boot:run

# Linux/Mac
./mvnw clean install
./mvnw spring-boot:run
```

## Running Tests

### Event Gateway Tests
```bash
cd event-gateway
mvn test
```

### Account Service Tests
```bash
cd account-service
mvn test
```

### Run All Tests
```bash
# Windows
cd event-gateway && mvnw.cmd test
cd ../account-service && mvnw.cmd test

# Linux/Mac
cd event-gateway && ./mvnw test
cd ../account-service && ./mvnw test
```

## API Usage Examples

### Submit an Event
```bash
curl -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{
    "eventId": "evt-001",
    "accountId": "acct-123",
    "type": "CREDIT",
    "amount": 150.00,
    "currency": "USD",
    "eventTimestamp": "2026-05-15T14:02:11Z",
    "metadata": {
      "source": "mainframe-batch",
      "batchId": "B-9042"
    }
  }'
```

### Get Event by ID
```bash
curl http://localhost:8080/events/evt-001
```

### Get Events for Account
```bash
curl http://localhost:8080/events?account=acct-123
```

### Get Account Balance
```bash
curl http://localhost:8081/accounts/acct-123/balance
```

### Get Account Details
```bash
curl http://localhost:8081/accounts/acct-123
```

## Testing Resiliency

### Test Circuit Breaker
1. Stop the Account Service:
```bash
docker-compose stop account-service
```

2. Submit events (will fail with 503):
```bash
curl -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{
    "eventId": "evt-002",
    "accountId": "acct-123",
    "type": "CREDIT",
    "amount": 100.00,
    "currency": "USD",
    "eventTimestamp": "2026-05-15T14:05:00Z"
  }'
```

3. Verify events are still saved:
```bash
curl http://localhost:8080/events/evt-002
```

4. Restart Account Service:
```bash
docker-compose start account-service
```

## Monitoring

### View Logs
```bash
# Event Gateway logs
docker-compose logs -f event-gateway

# Account Service logs
docker-compose logs -f account-service
```

### Prometheus Metrics
```bash
# Event Gateway metrics
curl http://localhost:8080/actuator/prometheus

# Account Service metrics
curl http://localhost:8081/actuator/prometheus
```

### Health Checks
```bash
curl http://localhost:8080/health
curl http://localhost:8081/health
```

## Resiliency Pattern Choice

**Circuit Breaker** was chosen for the following reasons:

1. **Fast Failure**: Prevents cascading failures by failing fast when Account Service is down
2. **Resource Protection**: Stops exhausting Gateway resources with failing requests
3. **Automatic Recovery**: Automatically tests service recovery and closes circuit when healthy
4. **User Experience**: Provides immediate feedback rather than hanging requests
5. **Observability**: Circuit state is exposed via health endpoint and metrics

Alternative patterns considered:
- **Bulkhead**: Would isolate thread pools but doesn't prevent calls to failing service
- **Retry with Backoff**: Could overwhelm a struggling service and increase latency
- **Circuit Breaker** provides the best balance of protection and recovery

## Test Coverage

### Event Gateway Tests
- ✅ Event creation and validation
- ✅ Idempotency handling
- ✅ Out-of-order event processing
- ✅ Trace ID propagation
- ✅ Circuit breaker behavior
- ✅ Graceful degradation
- ✅ Health checks

### Account Service Tests
- ✅ Transaction processing
- ✅ Idempotency handling
- ✅ Balance calculation
- ✅ Trace ID propagation
- ✅ Validation
- ✅ Health checks

## Technology Stack

- **Framework**: Spring Boot 3.2.0
- **Language**: Java 17
- **Database**: H2 (in-memory)
- **Resiliency**: Resilience4j
- **Metrics**: Micrometer + Prometheus
- **Logging**: Logback + Logstash Encoder
- **Testing**: JUnit 5, MockMvc, Mockito
- **Containerization**: Docker, Docker Compose

## Project Structure

```
event-ledger/
├── event-gateway/
│   ├── src/
│   │   ├── main/java/com/eventledger/gateway/
│   │   │   ├── client/          # Account Service client with circuit breaker
│   │   │   ├── controller/      # REST controllers
│   │   │   ├── dto/             # Data transfer objects
│   │   │   ├── exception/       # Exception handlers
│   │   │   ├── filter/          # Trace filter
│   │   │   ├── model/           # JPA entities
│   │   │   ├── repository/      # Data repositories
│   │   │   └── service/         # Business logic
│   │   └── test/                # Integration tests
│   ├── Dockerfile
│   └── pom.xml
├── account-service/
│   ├── src/
│   │   ├── main/java/com/eventledger/account/
│   │   │   ├── controller/      # REST controllers
│   │   │   ├── dto/             # Data transfer objects
│   │   │   ├── filter/          # Trace filter
│   │   │   ├── model/           # JPA entities
│   │   │   ├── repository/      # Data repositories
│   │   │   └── service/         # Business logic
│   │   └── test/                # Integration tests
│   ├── Dockerfile
│   └── pom.xml
├── docker-compose.yml
└── README.md
```

## License

This project is created as part of a technical assessment.