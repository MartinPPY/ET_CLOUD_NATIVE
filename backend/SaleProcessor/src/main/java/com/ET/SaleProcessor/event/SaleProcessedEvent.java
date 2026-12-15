package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleProcessedEvent(
        String eventId,
        String saleId,
        String correlationId,
        String storeId,
        List<SaleProcessedItemEvent> items,
        Integer total,
        Instant eventTime,
        Instant processedAt
) {
}
