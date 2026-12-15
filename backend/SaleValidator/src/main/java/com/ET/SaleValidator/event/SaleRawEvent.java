package com.ET.SaleValidator.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleRawEvent(
        String eventId,
        String saleId,
        String correlationId,
        String storeId,
        Instant eventTime,
        List<SaleRawItemEvent> items
) {
}
