package com.ET.Venta.dto;

import com.ET.Venta.entity.SaleStatus;
import java.time.Instant;

public record CreateSaleResponse(
        String saleId,
        SaleStatus status,
        Instant createdAt
) {
}
