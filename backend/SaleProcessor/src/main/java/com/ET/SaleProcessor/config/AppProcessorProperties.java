package com.ET.SaleProcessor.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.processor")
@Getter
@Setter
public class AppProcessorProperties {

    private String applicationId = "sales-business-processor";
    private String stateDir = "/var/lib/kafka-streams";
    private long commitIntervalMs = 1000L;
    private long cacheMaxBytes = 0L;
    /**
     * Kafka Streams processing.guarantee. exactly_once_v2 commits the dedup store, the outputs and the
     * consumed offsets in one transaction, so a crash can neither lose nor duplicate a sale.
     */
    private String processingGuarantee = "exactly_once_v2";
    private Topics topics = new Topics();
    private Duration windowSize = Duration.ofMinutes(1);
    private Duration windowGrace = Duration.ofSeconds(15);
    private int maxItemQuantity = 100;
    private int maxSaleTotal = 50_000_000;

    @Getter
    @Setter
    public static class Topics {
        private String salesValidated = "ventas-validadas";
        private String salesProcessed = "ventas-procesadas";
        private String salesRejected = "ventas-rechazadas";
        private String salesAggregated = "ventas-agregadas";
        private String salesRawDlq = "ventas-raw-dlq";
    }
}
