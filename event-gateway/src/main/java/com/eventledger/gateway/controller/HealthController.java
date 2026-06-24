package com.eventledger.gateway.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@Slf4j
public class HealthController {
    
    private final DataSource dataSource;
    
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> health = new HashMap<>();
        health.put("status", "UP");
        health.put("service", "event-gateway");
        
        // Check database connectivity
        try (Connection connection = dataSource.getConnection()) {
            boolean isValid = connection.isValid(2);
            health.put("database", isValid ? "UP" : "DOWN");
        } catch (Exception e) {
            log.error("Database health check failed", e);
            health.put("database", "DOWN");
            health.put("status", "DEGRADED");
        }
        
        return ResponseEntity.ok(health);
    }
}
