package com.ET.Administrador.dto;

public record SaleStatusResponse(
        String saleId,
        SaleStatus status,
        String reason
) {
}
