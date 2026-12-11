package com.ET.Venta.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ProductRequest(
        @Size(max = 64) String id,
        @NotBlank @Size(max = 64) String sku,
        @NotBlank @Size(max = 255) String name,
        @Size(max = 1000) String description,
        @NotNull @Min(0) Integer price,
        @NotNull @Min(0) Integer stock,
        @Size(max = 1024) String imageUrl
) {
}
