package com.ET.Venta.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StoreRequest(
        @Size(max = 64) String id,
        @NotBlank @Size(max = 255) String name
) {
}
