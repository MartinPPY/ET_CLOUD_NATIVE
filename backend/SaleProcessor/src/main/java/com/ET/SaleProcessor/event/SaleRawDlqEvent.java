package com.ET.SaleProcessor.event;

import java.time.Instant;
import java.util.List;

/**
 * Envelope published to ventas-raw-dlq. Same JSON contract as the one written by SaleValidator, so
 * every DLQ entry carries the original payload, its source topic and the reasons.
 */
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
