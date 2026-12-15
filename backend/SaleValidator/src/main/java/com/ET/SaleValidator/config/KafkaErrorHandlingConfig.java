package com.ET.SaleValidator.config;

import com.ET.SaleValidator.messaging.DlqRecoverer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import tools.jackson.databind.ObjectMapper;

/**
 * Error handling of the ventas-raw listener. Invalid sales are not errors: SaleValidationService already
 * routes them to the DLQ. This handler covers infrastructure failures (for example a broker unreachable
 * while publishing to ventas-validadas): they are retried with exponential backoff without committing the
 * offset and, once the retries run out, the original record goes to ventas-raw-dlq. Spring Boot plugs this
 * bean into the auto-configured listener container factory.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaErrorHandlingConfig {

    @Bean
    DefaultErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            AppValidatorProperties properties
    ) {
        AppValidatorProperties.Retry retry = properties.getRetry();
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(retry.getMaxRetries());
        backOff.setInitialInterval(retry.getInitialInterval().toMillis());
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(retry.getMaxInterval().toMillis());

        DlqRecoverer recoverer = new DlqRecoverer(kafkaTemplate, objectMapper, properties.getTopics().getSalesRawDlq());
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        return handler;
    }
}
