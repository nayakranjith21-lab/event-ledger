package com.eventledger.gateway.controller;

import com.eventledger.gateway.dto.EventRequest;
import com.eventledger.gateway.dto.EventResponse;
import com.eventledger.gateway.service.EventService;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/events")
@RequiredArgsConstructor
@Slf4j
public class EventController {
    
    private final EventService eventService;
    
    @PostMapping
    @RateLimiter(name = "eventApi")
    public ResponseEntity<EventResponse> createEvent(@Valid @RequestBody EventRequest request) {
        log.info("Received POST /events request for eventId: {}", request.getEventId());
        
        EventResponse response = eventService.createEvent(request);
        
        // Return 200 OK for duplicate events (idempotency), 201 Created for new events
        HttpStatus status = response.getCreatedAt() != null && 
                           response.getEventTimestamp().isBefore(response.getCreatedAt()) 
                           ? HttpStatus.CREATED 
                           : HttpStatus.OK;
        
        return ResponseEntity.status(status).body(response);
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<EventResponse> getEventById(@PathVariable("id") String eventId) {
        log.info("Received GET /events/{} request", eventId);
        
        return eventService.getEventById(eventId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
    
    @GetMapping
    public ResponseEntity<List<EventResponse>> getEventsByAccount(
            @RequestParam("account") String accountId) {
        log.info("Received GET /events?account={} request", accountId);
        
        List<EventResponse> events = eventService.getEventsByAccount(accountId);
        return ResponseEntity.ok(events);
    }
}
