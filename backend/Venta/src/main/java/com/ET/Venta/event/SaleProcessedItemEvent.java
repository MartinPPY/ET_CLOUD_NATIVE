package com.ET.Venta.event;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleProcessedItemEvent(
        String productId,
        @JsonAlias("name") String productName,
        Integer quantity,
        Integer unitPrice
) {
}
