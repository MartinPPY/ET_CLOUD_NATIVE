package com.ET.Venta.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record CreateSaleRequest(
        @NotBlank String storeId,
        @NotEmpty @Valid List<CreateSaleItemRequest> items
) {
}
