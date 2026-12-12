package com.ET.Administrador.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.crud")
public record CrudClientProperties(
        String baseUrl,
        long connectTimeoutMs,
        long readTimeoutMs
) {
    public CrudClientProperties {
        baseUrl = (baseUrl == null || baseUrl.isBlank()) ? "http://localhost:8081" : baseUrl.trim();
        connectTimeoutMs = connectTimeoutMs <= 0 ? 3000L : connectTimeoutMs;
        readTimeoutMs = readTimeoutMs <= 0 ? 10000L : readTimeoutMs;
    }
}
