package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleRejectedEvent(
        String eventId,
        String saleId,
        String correlationId,
        String reason,
        String stage,
        Instant rejectedAt
) {
}
