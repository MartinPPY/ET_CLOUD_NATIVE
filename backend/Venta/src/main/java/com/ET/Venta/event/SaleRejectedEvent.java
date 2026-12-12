package com.ET.Venta.event;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleRejectedEvent(
        String saleId,
        String correlationId,
        @JsonAlias("rejectionReason") String reason,
        @JsonAlias("rejectedAt") Instant processedAt
) {
}
