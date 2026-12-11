package com.ET.Venta.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateSaleItemRequest(
        @NotBlank String productId,
        @NotNull @Min(1) Integer quantity
) {
}
