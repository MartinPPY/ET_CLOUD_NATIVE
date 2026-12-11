package com.ET.Administrador.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.auth")
public record AuthProperties(
        String mode,
        String issuerUri,
        String audience
) {
    public AuthProperties {
        mode = (mode == null || mode.isBlank()) ? "entra" : mode.trim();
        issuerUri = issuerUri == null ? "" : issuerUri.trim();
        audience = audience == null ? "" : audience.trim();
    }
}
