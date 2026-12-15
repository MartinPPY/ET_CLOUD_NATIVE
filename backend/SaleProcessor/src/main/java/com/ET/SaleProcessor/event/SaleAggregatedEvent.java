package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleAggregatedEvent(
        String storeId,
        Instant windowStart,
        Instant windowEnd,
        long salesCount,
        long totalUnits,
        long totalAmount,
        Instant lastEventTime,
        Instant updatedAt
) {
}
