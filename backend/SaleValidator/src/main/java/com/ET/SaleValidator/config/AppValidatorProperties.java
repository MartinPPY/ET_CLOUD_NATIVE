package com.ET.SaleValidator.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.validator")
@Getter
@Setter
public class AppValidatorProperties {

    private Topics topics = new Topics();
    private Duration maxPastAge = Duration.ofDays(30);
    private Duration maxFutureSkew = Duration.ofMinutes(5);
    private Retry retry = new Retry();

    /** Backoff of the ventas-raw listener before a record is sent to the DLQ (1s, 2s, 4s ... up to maxInterval). */
    @Getter
    @Setter
    public static class Retry {
        private int maxRetries = 8;
        private Duration initialInterval = Duration.ofSeconds(1);
        private Duration maxInterval = Duration.ofSeconds(60);
    }

    @Getter
    @Setter
    public static class Topics {
        private String salesRaw = "ventas-raw";
        private String salesValidated = "ventas-validadas";
        private String salesRawDlq = "ventas-raw-dlq";
        private String salesRejected = "ventas-rechazadas";
    }
}
