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

    @Getter
    @Setter
    public static class Topics {
        private String salesRaw = "ventas-raw";
        private String salesValidated = "ventas-validadas";
        private String salesRawDlq = "ventas-raw-dlq";
        private String salesRejected = "ventas-rechazadas";
    }
}
