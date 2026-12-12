package com.ET.Venta.dto;

import com.ET.Venta.entity.SaleStatus;
import java.time.Instant;
import java.util.List;

public record ProcessedSaleResponse(
        String saleId,
        String storeId,
        SaleStatus status,
        List<SaleItemDto> items,
        Integer total,
        Instant eventTime,
        Instant processedAt
) {
}
