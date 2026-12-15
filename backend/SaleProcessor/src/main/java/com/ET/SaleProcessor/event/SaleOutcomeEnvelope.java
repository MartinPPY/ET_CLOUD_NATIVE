package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleOutcomeEnvelope(
        String outcomeType,
        String eventId,
        String saleId,
        String correlationId,
        SaleProcessedEvent processedEvent,
        SaleRejectedEvent rejectedEvent
) {

    public static final String OUTCOME_PROCESSED = "PROCESSED";
    public static final String OUTCOME_REJECTED = "REJECTED";

    public static SaleOutcomeEnvelope processed(SaleProcessedEvent event) {
        return new SaleOutcomeEnvelope(
                OUTCOME_PROCESSED,
                event.eventId(),
                event.saleId(),
                event.correlationId(),
                event,
                null
        );
    }

    public static SaleOutcomeEnvelope rejected(SaleRejectedEvent event) {
        return new SaleOutcomeEnvelope(
                OUTCOME_REJECTED,
                event.eventId(),
                event.saleId(),
                event.correlationId(),
                null,
                event
        );
    }

    public boolean isProcessed() {
        return OUTCOME_PROCESSED.equals(outcomeType) && processedEvent != null;
    }

    public boolean isRejected() {
        return OUTCOME_REJECTED.equals(outcomeType) && rejectedEvent != null;
    }
}
