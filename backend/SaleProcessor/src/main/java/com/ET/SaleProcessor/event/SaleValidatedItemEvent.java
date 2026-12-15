package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleValidatedItemEvent(
        String productId,
        @JsonAlias("name") String productName,
        Integer quantity,
        Integer unitPrice
) {
}
