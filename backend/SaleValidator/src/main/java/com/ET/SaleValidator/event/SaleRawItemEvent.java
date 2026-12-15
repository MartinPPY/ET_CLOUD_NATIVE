package com.ET.SaleValidator.event;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaleRawItemEvent(
        String productId,
        @JsonAlias("name") String productName,
        Integer quantity,
        Integer unitPrice
) {
}
