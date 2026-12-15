package com.ET.Venta.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.kafka")
@Getter
@Setter
public class AppKafkaProperties {

    private boolean enabled = true;
    private Topics topics = new Topics();

    @Getter
    @Setter
    public static class Topics {
        private String salesRaw = "ventas-raw";
        private String salesProcessed = "ventas-procesadas";
        private String salesRejected = "ventas-rechazadas";
        private String salesRawDlq = "ventas-raw-dlq";
    }
}
