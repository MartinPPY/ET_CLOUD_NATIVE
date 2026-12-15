package com.ET.SaleValidator.event;

import java.time.Instant;
import java.util.List;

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
