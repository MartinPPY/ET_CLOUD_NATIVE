package com.ET.Venta.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.outbox")
@Getter
@Setter
public class AppOutboxProperties {

    private int batchSize = 50;
    private int maxRetries = 5;
    private long pollIntervalMs = 2000L;
    /** Backoff of the first retry; it doubles on every failure up to maxBackoff. */
    private Duration initialBackoff = Duration.ofSeconds(2);
    private Duration maxBackoff = Duration.ofMinutes(5);
}
