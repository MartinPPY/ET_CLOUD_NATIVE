package com.ET.SaleValidator.event;

public record SaleValidatedItemEvent(
        String productId,
        String productName,
        Integer quantity,
        Integer unitPrice
) {
}
