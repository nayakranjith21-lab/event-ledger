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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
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
        Mockito.reset(accountServiceClient);
    }

    @Test
    void testCircuitBreaker_OpensAfterFailures() throws Exception {
        doThrow(new AccountServiceUnavailableException("Account Service is currently unavailable. Please try again later."))
                .when(accountServiceClient)
                .applyTransaction(anyString(), any(TransactionRequest.class));

        for (int i = 0; i < 6; i++) {
            EventRequest request = createEventRequest("evt-cb-" + i, "acct-123", EventType.CREDIT, "100.00");

            mockMvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request)))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.error").value("Service Unavailable"));
        }

        verify(accountServiceClient, atMost(6)).applyTransaction(anyString(), any(TransactionRequest.class));
    }

    @Test
    void testCircuitBreaker_FallbackMessage() throws Exception {
        doThrow(new AccountServiceUnavailableException("Account Service is currently unavailable. Please try again later."))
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
        doThrow(new AccountServiceUnavailableException("Account Service is currently unavailable. Please try again later."))
                .when(accountServiceClient)
                .applyTransaction(anyString(), any(TransactionRequest.class));

        EventRequest request = createEventRequest("evt-saved-001", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable());

        mockMvc.perform(get("/events/evt-saved-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value("evt-saved-001"));
    }

    @Test
    void testCircuitBreaker_SuccessfulCall() throws Exception {
        doNothing().when(accountServiceClient)
                .applyTransaction(anyString(), any(TransactionRequest.class));

        EventRequest request = createEventRequest("evt-success-001", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventId").value("evt-success-001"));

        verify(accountServiceClient).applyTransaction(anyString(), any(TransactionRequest.class));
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
