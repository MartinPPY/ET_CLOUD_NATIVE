package com.ET.Venta.config;

import com.ET.Venta.messaging.DlqRecoverer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import tools.jackson.databind.ObjectMapper;

/**
 * Error handling of the ventas-procesadas / ventas-rechazadas listeners. A transient failure (for example
 * PostgreSQL down) is retried with exponential backoff without committing the offset; when the retries run
 * out, or the payload can never be processed (IllegalArgumentException), the record goes to ventas-raw-dlq.
 * Spring Boot plugs this bean into the auto-configured listener container factory.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaErrorHandlingConfig {

    @Bean
    DefaultErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            AppKafkaProperties kafkaProperties,
            AppKafkaRetryProperties retryProperties
    ) {
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(retryProperties.getMaxRetries());
        backOff.setInitialInterval(retryProperties.getInitialInterval().toMillis());
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(retryProperties.getMaxInterval().toMillis());

        DlqRecoverer recoverer = new DlqRecoverer(kafkaTemplate, objectMapper, kafkaProperties.getTopics().getSalesRawDlq());
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        return handler;
    }
}
