package com.eventledger.gateway;

import com.eventledger.gateway.client.AccountServiceClient;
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
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class EventGatewayIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EventRepository eventRepository;

    @MockBean
    private AccountServiceClient accountServiceClient;

    @BeforeEach
    void setUp() {
        eventRepository.deleteAll();
        Mockito.reset(accountServiceClient);
        doNothing().when(accountServiceClient).applyTransaction(anyString(), any(TransactionRequest.class));
    }

    @Test
    void testCreateEvent_Success() throws Exception {
        EventRequest request = createEventRequest("evt-001", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventId").value("evt-001"))
                .andExpect(jsonPath("$.accountId").value("acct-123"))
                .andExpect(jsonPath("$.type").value("CREDIT"))
                .andExpect(jsonPath("$.amount").value(100.00));
    }

    @Test
    void testCreateEvent_Idempotency() throws Exception {
        EventRequest request = createEventRequest("evt-002", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value("evt-002"));

        assertEquals(1, eventRepository.count());
    }

    @Test
    void testCreateEvent_ValidationError() throws Exception {
        EventRequest request = createEventRequest("", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }

    @Test
    void testCreateEvent_NegativeAmount() throws Exception {
        EventRequest request = createEventRequest("evt-003", "acct-123", EventType.CREDIT, "-100.00");

        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void testGetEventById_Success() throws Exception {
        EventRequest request = createEventRequest("evt-004", "acct-123", EventType.CREDIT, "100.00");

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/events/evt-004"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value("evt-004"))
                .andExpect(jsonPath("$.accountId").value("acct-123"));
    }

    @Test
    void testGetEventById_NotFound() throws Exception {
        mockMvc.perform(get("/events/non-existent"))
                .andExpect(status().isNotFound());
    }

    @Test
    void testGetEventsByAccount_OrderedByTimestamp() throws Exception {
        Instant now = Instant.now();

        EventRequest event1 = createEventRequestWithTimestamp("evt-101", "acct-999",
                EventType.CREDIT, "100.00", now.plusSeconds(60));
        EventRequest event2 = createEventRequestWithTimestamp("evt-102", "acct-999",
                EventType.DEBIT, "50.00", now.plusSeconds(30));
        EventRequest event3 = createEventRequestWithTimestamp("evt-103", "acct-999",
                EventType.CREDIT, "75.00", now);

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(event1)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(event3)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(event2)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/events?account=acct-999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].eventId").value("evt-103"))
                .andExpect(jsonPath("$[1].eventId").value("evt-102"))
                .andExpect(jsonPath("$[2].eventId").value("evt-101"));
    }

    @Test
    void testHealthEndpoint() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("event-gateway"));
    }

    @Test
    void testTraceIdPropagation() throws Exception {
        EventRequest request = createEventRequest("evt-trace-001", "acct-123", EventType.CREDIT, "100.00");

        MvcResult result = mockMvc.perform(post("/events")
                        .header("X-Trace-Id", "test-trace-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Trace-Id"))
                .andReturn();

        String traceId = result.getResponse().getHeader("X-Trace-Id");
        assertEquals("test-trace-123", traceId);
    }

    private EventRequest createEventRequest(String eventId, String accountId,
                                            EventType type, String amount) {
        return createEventRequestWithTimestamp(eventId, accountId, type, amount, Instant.now());
    }

    private EventRequest createEventRequestWithTimestamp(String eventId, String accountId,
                                                         EventType type, String amount, Instant timestamp) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("source", "test");

        return EventRequest.builder()
                .eventId(eventId)
                .accountId(accountId)
                .type(type)
                .amount(new BigDecimal(amount))
                .currency("USD")
                .eventTimestamp(timestamp)
                .metadata(metadata)
                .build();
    }
}
