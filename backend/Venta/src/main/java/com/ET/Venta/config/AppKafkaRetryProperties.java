package com.ET.Venta.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Backoff of the Kafka listeners before a record is sent to the DLQ (1s, 2s, 4s ... up to maxInterval). */
@Component
@ConfigurationProperties(prefix = "app.kafka.retry")
@Getter
@Setter
public class AppKafkaRetryProperties {

    private int maxRetries = 8;
    private Duration initialInterval = Duration.ofSeconds(1);
    private Duration maxInterval = Duration.ofSeconds(60);
}
