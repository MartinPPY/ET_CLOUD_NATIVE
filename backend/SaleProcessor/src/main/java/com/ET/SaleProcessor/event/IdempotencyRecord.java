package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record IdempotencyRecord(
        String eventId,
        String saleId,
        String outcomeType,
        Instant recordedAt
) {
}
