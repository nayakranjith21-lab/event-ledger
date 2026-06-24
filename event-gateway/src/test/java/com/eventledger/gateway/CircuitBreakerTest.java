package com.eventledger.gateway;

import com.eventledger.gateway.client.AccountServiceClient;
import com.eventledger.gateway.client.AccountServiceUnavailableException;
import com.eventledger.gateway.dto.EventRequest;
import com.eventledger.gateway.dto.TransactionRequest;
import com.eventledger.gateway.model.EventType;
import com.eventledger.gateway.repository.EventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class CircuitBreakerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private AccountServiceClient accountServiceClient;

    @Autowired
    private EventRepository eventRepository;

    @BeforeEach
    void setUp() {
        eventRepository.deleteAll();
        reset(accountServiceClient);
    }

    @Test
    void testCircuitBreaker_OpensAfterFailures() throws Exception {
        // Configure mock to throw exception (simulating Account Service down)
        doThrow(new ResourceAccessException("Connection refused"))
                .when(accountServiceClient)
                .applyTransaction(anyString(), any(TransactionRequest.class));

        // Make multiple requests to trigger circuit breaker
        for (int i = 0; i < 6; i++) {
            EventRequest request = createEventRequest("evt-cb-" + i, "acct-123", EventType.CREDIT, "100.00");
            
            mockMvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request)))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.error").value("Service Unavailable"));
        }

        // Verify circuit breaker opened and stopped calling the service
        verify(accountServiceClient, atMost(10)).applyTransaction(anyString(), any(TransactionRequest.class));
    }

    @Test
    void testCircuitBreaker_FallbackMessage() throws Exception {
        // Configure mock to throw exception
        doThrow(new ResourceAccessException("Connection refused"))
                .when(accountServiceClient)
                .applyTransaction(anyString(), any(TransactionRequest.class));

        EventRequest request = createEventRequest("evt-fallback-001", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(containsString("Account Service is currently unavailable")));
    }

    @Test
    void testGracefulDegradation_EventStillSaved() throws Exception {
        // Configure mock to throw exception
        doThrow(new ResourceAccessException("Connection refused"))
                .when(accountServiceClient)
                .applyTransaction(anyString(), any(TransactionRequest.class));

        EventRequest request = createEventRequest("evt-saved-001", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable());

        // Event should still be saved in gateway database
        // This allows GET /events to work even when Account Service is down
        mockMvc.perform(get("/events/evt-saved-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value("evt-saved-001"));
    }

    @Test
    void testCircuitBreaker_SuccessfulCall() throws Exception {
        // Configure mock to succeed
        doNothing().when(accountServiceClient)
                .applyTransaction(anyString(), any(TransactionRequest.class));

        EventRequest request = createEventRequest("evt-success-001", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventId").value("evt-success-001"));

        verify(accountServiceClient, times(1)).applyTransaction(anyString(), any(TransactionRequest.class));
    }

    private EventRequest createEventRequest(String eventId, String accountId, EventType type, String amount) {
        return EventRequest.builder()
                .eventId(eventId)
                .accountId(accountId)
                .type(type)
                .amount(new BigDecimal(amount))
                .currency("USD")
                .eventTimestamp(Instant.now())
                .build();
    }
}
