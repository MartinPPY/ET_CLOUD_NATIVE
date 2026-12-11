package com.ET.Administrador.dto;

import java.math.BigDecimal;

public record ProductDto(
        String id,
        String sku,
        String name,
        String description,
        BigDecimal price,
        Integer stock,
        String imageUrl
) {
}
