package com.ET.Administrador.dto;

import java.time.Instant;

public record CreateSaleResponse(
        String saleId,
        SaleStatus status,
        Instant createdAt
) {
}
