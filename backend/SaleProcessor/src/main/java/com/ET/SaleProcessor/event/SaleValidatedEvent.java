package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleValidatedEvent(
        String eventId,
        String saleId,
        String correlationId,
        String storeId,
        Instant eventTime,
        Instant validatedAt,
        List<SaleValidatedItemEvent> items
) {
}
