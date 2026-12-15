package com.ET.SaleValidator.event;

import java.time.Instant;

public record SaleRejectedEvent(
        String eventId,
        String saleId,
        String correlationId,
        String reason,
        String stage,
        Instant rejectedAt
) {
}
