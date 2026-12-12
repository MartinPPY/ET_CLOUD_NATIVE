package com.ET.Venta.dto;

public record SaleItemDto(
        String productId,
        String name,
        Integer quantity,
        Integer unitPrice
) {
}
