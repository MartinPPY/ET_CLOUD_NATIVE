package com.ET.Venta.event;

public record SaleRawItemEvent(
        String productId,
        String productName,
        Integer quantity,
        Integer unitPrice
) {
}
