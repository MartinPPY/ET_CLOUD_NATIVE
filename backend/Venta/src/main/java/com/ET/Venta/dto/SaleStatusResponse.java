package com.ET.Venta.dto;

import com.ET.Venta.entity.SaleStatus;

public record SaleStatusResponse(
        String saleId,
        SaleStatus status,
        String reason
) {
}
