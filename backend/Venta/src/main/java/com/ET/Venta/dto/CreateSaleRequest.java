package com.ET.Venta.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.time.Instant;
import java.util.List;

public record CreateSaleRequest(
        @NotBlank String storeId,
        @NotEmpty @Valid List<CreateSaleItemRequest> items,
        Instant eventTime
) {
    public CreateSaleRequest(String storeId, List<CreateSaleItemRequest> items) {
        this(storeId, items, null);
    }
}
