package com.ET.SaleValidator.messaging;

import com.ET.SaleValidator.config.AppValidatorProperties;
import com.ET.SaleValidator.event.SaleRawDlqEvent;
import com.ET.SaleValidator.event.SaleRejectedEvent;
import com.ET.SaleValidator.event.SaleValidatedEvent;
import com.ET.SaleValidator.service.SaleValidationService;
import com.ET.SaleValidator.service.ValidationOutcome;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class SaleRawKafkaConsumer {

    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    public static final String HEADER_EVENT_ID = "X-Event-Id";
    public static final String HEADER_EVENT_TYPE = "X-Event-Type";

    private static final String UNKNOWN_KEY = "unknown";
    private static final long SEND_TIMEOUT_SECONDS = 10L;

    private final SaleValidationService validationService;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final AppValidatorProperties properties;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = "${app.validator.topics.sales-raw:ventas-raw}",
            groupId = "${spring.kafka.consumer.group-id:sales-validator}"
    )
    public void onSaleRaw(ConsumerRecord<String, String> record) {
        String headerCorrelationId = readHeader(record, HEADER_CORRELATION_ID);
        String headerEventId = readHeader(record, HEADER_EVENT_ID);

        ValidationOutcome outcome = validationService.validate(
                record.key(),
                record.value(),
                headerCorrelationId,
                headerEventId,
                record.topic()
        );

        if (outcome.valid()) {
            SaleValidatedEvent validated = outcome.validatedEvent();
            sendEvent(
                    properties.getTopics().getSalesValidated(),
                    validated.saleId(),
                    objectMapper.writeValueAsString(validated),
                    validated.correlationId(),
                    validated.eventId(),
                    "SALE_VALIDATED"
            );
            log.info("Validated saleId={} eventId={} -> {}",
                    validated.saleId(), validated.eventId(), properties.getTopics().getSalesValidated());
            return;
        }

        SaleRawDlqEvent dlq = outcome.dlqEvent();
        String dlqKey = hasText(dlq.saleId()) ? dlq.saleId() : UNKNOWN_KEY;
        sendEvent(
                properties.getTopics().getSalesRawDlq(),
                dlqKey,
                objectMapper.writeValueAsString(dlq),
                dlq.correlationId(),
                dlq.eventId(),
                "SALE_RAW_DLQ"
        );

        SaleRejectedEvent rejected = outcome.rejectedEvent();
        if (rejected != null) {
            sendEvent(
                    properties.getTopics().getSalesRejected(),
                    rejected.saleId(),
                    objectMapper.writeValueAsString(rejected),
                    rejected.correlationId(),
                    rejected.eventId(),
                    "SALE_REJECTED"
            );
            log.warn("Rejected invalid saleId={} eventId={} reason='{}' -> {} + {}",
                    rejected.saleId(),
                    rejected.eventId(),
                    rejected.reason(),
                    properties.getTopics().getSalesRawDlq(),
                    properties.getTopics().getSalesRejected());
        } else {
            log.warn("Sent uncorrelated invalid raw event to {} (errors={})",
                    properties.getTopics().getSalesRawDlq(), dlq.errors());
        }
    }

    private void sendEvent(
            String topic,
            String key,
            String payload,
            String correlationId,
            String eventId,
            String eventType
    ) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, payload);
        if (hasText(correlationId)) {
            record.headers().add(new RecordHeader(HEADER_CORRELATION_ID, correlationId.getBytes(StandardCharsets.UTF_8)));
        }
        if (hasText(eventId)) {
            record.headers().add(new RecordHeader(HEADER_EVENT_ID, eventId.getBytes(StandardCharsets.UTF_8)));
        }
        if (hasText(eventType)) {
            record.headers().add(new RecordHeader(HEADER_EVENT_TYPE, eventType.getBytes(StandardCharsets.UTF_8)));
        }

        try {
            kafkaTemplate.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing to topic " + topic, ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish message to topic " + topic, ex);
        }
    }

    private String readHeader(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        if (header == null || header.value() == null) {
            return null;
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
