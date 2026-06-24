package com.eventledger.gateway.service;

import com.eventledger.gateway.client.AccountServiceClient;
import com.eventledger.gateway.dto.EventRequest;
import com.eventledger.gateway.dto.EventResponse;
import com.eventledger.gateway.dto.TransactionRequest;
import com.eventledger.gateway.model.Event;
import com.eventledger.gateway.repository.EventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@Slf4j
public class EventService {
    
    private final EventRepository eventRepository;
    private final AccountServiceClient accountServiceClient;
    private final ObjectMapper objectMapper;
    private final Counter eventCreatedCounter;
    private final Counter eventDuplicateCounter;
    
    public EventService(
            EventRepository eventRepository,
            AccountServiceClient accountServiceClient,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry) {
        this.eventRepository = eventRepository;
        this.accountServiceClient = accountServiceClient;
        this.objectMapper = objectMapper;
        
        // Custom metrics
        this.eventCreatedCounter = Counter.builder("events.created")
                .description("Total number of events created")
                .register(meterRegistry);
        
        this.eventDuplicateCounter = Counter.builder("events.duplicate")
                .description("Total number of duplicate event submissions")
                .register(meterRegistry);
    }
    
    public boolean eventExists(String eventId) {
        return eventRepository.findByEventId(eventId).isPresent();
    }

    public EventResponse createEvent(EventRequest request) {
        MDC.put("eventId", request.getEventId());
        MDC.put("accountId", request.getAccountId());
        
        log.info("Processing event submission: eventId={}, accountId={}, type={}, amount={}",
                request.getEventId(), request.getAccountId(), request.getType(), request.getAmount());
        
        // Check for idempotency - if event already exists, return it
        Optional<Event> existingEvent = eventRepository.findByEventId(request.getEventId());
        if (existingEvent.isPresent()) {
            log.info("Duplicate event detected: eventId={}", request.getEventId());
            eventDuplicateCounter.increment();
            return mapToResponse(existingEvent.get());
        }
        
        // Save event first (in separate transaction) to ensure it's persisted even if Account Service fails
        Event event = saveEvent(request);
        log.debug("Event saved to database: id={}", event.getId());
        
        // Apply transaction to Account Service (may throw exception)
        TransactionRequest transactionRequest = TransactionRequest.builder()
                .eventId(request.getEventId())
                .type(request.getType().name())  // Convert EventType enum to String
                .amount(request.getAmount())
                .currency(request.getCurrency())
                .eventTimestamp(request.getEventTimestamp())
                .build();
        
        accountServiceClient.applyTransaction(request.getAccountId(), transactionRequest);
        
        eventCreatedCounter.increment();
        log.info("Event created successfully: eventId={}", request.getEventId());
        
        return mapToResponse(event);
    }
    
    @Transactional
    private Event saveEvent(EventRequest request) {
        Event event = Event.builder()
                .eventId(request.getEventId())
                .accountId(request.getAccountId())
                .type(request.getType())
                .amount(request.getAmount())
                .currency(request.getCurrency())
                .eventTimestamp(request.getEventTimestamp())
                .metadata(serializeMetadata(request.getMetadata()))
                .build();
        
        return eventRepository.save(event);
    }
    
    public Optional<EventResponse> getEventById(String eventId) {
        MDC.put("eventId", eventId);
        log.debug("Retrieving event by ID: {}", eventId);
        
        return eventRepository.findByEventId(eventId)
                .map(this::mapToResponse);
    }
    
    public List<EventResponse> getEventsByAccount(String accountId) {
        MDC.put("accountId", accountId);
        log.debug("Retrieving events for account: {}", accountId);
        
        List<Event> events = eventRepository.findByAccountIdOrderByEventTimestampAsc(accountId);
        log.debug("Found {} events for account: {}", events.size(), accountId);
        
        return events.stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }
    
    private EventResponse mapToResponse(Event event) {
        return EventResponse.builder()
                .eventId(event.getEventId())
                .accountId(event.getAccountId())
                .type(event.getType())
                .amount(event.getAmount())
                .currency(event.getCurrency())
                .eventTimestamp(event.getEventTimestamp())
                .metadata(deserializeMetadata(event.getMetadata()))
                .createdAt(event.getCreatedAt())
                .build();
    }
    
    private String serializeMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize metadata", e);
            return null;
        }
    }
    
    @SuppressWarnings("unchecked")
    private Map<String, Object> deserializeMetadata(String metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.readValue(metadata, Map.class);
        } catch (JsonProcessingException e) {
            log.warn("Failed to deserialize metadata", e);
            return null;
        }
    }
}
