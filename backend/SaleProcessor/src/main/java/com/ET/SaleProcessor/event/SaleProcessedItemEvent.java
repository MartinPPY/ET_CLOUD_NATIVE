package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleProcessedItemEvent(
        String productId,
        String productName,
        Integer quantity,
        Integer unitPrice,
        Integer lineTotal
) {
}
