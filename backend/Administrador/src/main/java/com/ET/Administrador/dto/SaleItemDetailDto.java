package com.ET.Administrador.dto;

import java.math.BigDecimal;

public record SaleItemDetailDto(
        String productId,
        String name,
        Integer quantity,
        BigDecimal unitPrice
) {
}
