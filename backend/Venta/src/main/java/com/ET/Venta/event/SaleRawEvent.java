package com.ET.Venta.event;

import java.time.Instant;
import java.util.List;

public record SaleRawEvent(
        String eventId,
        String saleId,
        String correlationId,
        String storeId,
        Instant eventTime,
        List<SaleRawItemEvent> items
) {
}
