package com.eventledger.gateway.dto;

import com.eventledger.gateway.model.EventType;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EventRequest {
    
    @NotBlank(message = "eventId is required")
    private String eventId;
    
    @NotBlank(message = "accountId is required")
    private String accountId;
    
    @NotNull(message = "type is required")
    private EventType type;
    
    @NotNull(message = "amount is required")
    @DecimalMin(value = "0.01", message = "amount must be greater than 0")
    private BigDecimal amount;
    
    @NotBlank(message = "currency is required")
    private String currency;
    
    @NotNull(message = "eventTimestamp is required")
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'", timezone = "UTC")
    private Instant eventTimestamp;
    
    private Map<String, Object> metadata;
}
