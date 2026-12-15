package com.ET.SaleValidator.event;

import java.time.Instant;
import java.util.List;

public record SaleRawDlqEvent(
        String eventId,
        String saleId,
        String correlationId,
        String sourceTopic,
        String rawPayload,
        List<String> errors,
        Instant failedAt
) {
}
