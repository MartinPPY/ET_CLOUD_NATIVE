package com.ET.Venta.dto;

public record ProductDto(
        String id,
        String sku,
        String name,
        String description,
        Integer price,
        Integer stock,
        String imageUrl
) {
}
