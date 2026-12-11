package com.ET.Administrador.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ProcessedSaleDto(
        String saleId,
        String storeId,
        SaleStatus status,
        List<SaleItemDetailDto> items,
        BigDecimal total,
        Instant eventTime,
        Instant processedAt
) {
}
