package com.ET.Administrador.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record CreateSaleRequest(
        @NotBlank(message = "storeId is required")
        String storeId,

        @NotEmpty(message = "items must not be empty")
        @Valid
        List<CreateSaleItemRequest> items
) {
}
