package com.ET.SaleValidator.messaging;

import com.ET.SaleValidator.event.SaleRawDlqEvent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import tools.jackson.databind.ObjectMapper;

/**
 * Last step of the consumer error handling: wraps a record that could not be processed (retries
 * exhausted or not retryable) in the DLQ envelope and publishes it synchronously to ventas-raw-dlq.
 * If the DLQ publish itself fails the exception propagates and the error handler retries the record,
 * so nothing is lost.
 */
public class DlqRecoverer implements ConsumerRecordRecoverer {

    public static final String EVENT_TYPE = "SALE_DLQ_RETRY_EXHAUSTED";
    public static final String REASON_PREFIX = "RETRY_EXHAUSTED";

    private static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    private static final String HEADER_EVENT_ID = "X-Event-Id";
    private static final String HEADER_EVENT_TYPE = "X-Event-Type";
    private static final long SEND_TIMEOUT_SECONDS = 10L;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String dlqTopic;

    public DlqRecoverer(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper, String dlqTopic) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.dlqTopic = dlqTopic;
    }

    @Override
    public void accept(ConsumerRecord<?, ?> record, Exception exception) {
        String eventId = header(record, HEADER_EVENT_ID);
        String correlationId = header(record, HEADER_CORRELATION_ID);
        String saleId = record.key() != null ? record.key().toString() : null;
        Throwable cause = rootCause(exception);

        SaleRawDlqEvent dlqEvent = new SaleRawDlqEvent(
                eventId,
                saleId,
                correlationId,
                record.topic(),
                record.value() != null ? record.value().toString() : null,
                List.of(REASON_PREFIX + ": " + cause.getClass().getSimpleName() + ": " + cause.getMessage()),
                Instant.now()
        );

        ProducerRecord<String, String> dlqRecord = new ProducerRecord<>(
                dlqTopic,
                saleId != null ? saleId : "unknown",
                objectMapper.writeValueAsString(dlqEvent)
        );
        addHeader(dlqRecord, HEADER_EVENT_ID, eventId);
        addHeader(dlqRecord, HEADER_CORRELATION_ID, correlationId);
        addHeader(dlqRecord, HEADER_EVENT_TYPE, EVENT_TYPE);

        try {
            kafkaTemplate.send(dlqRecord).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing to " + dlqTopic, ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish to " + dlqTopic, ex);
        }
    }

    private static Throwable rootCause(Exception exception) {
        Throwable current = exception;
        while (current instanceof ListenerExecutionFailedException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header != null && header.value() != null ? new String(header.value(), StandardCharsets.UTF_8) : null;
    }

    private static void addHeader(ProducerRecord<String, String> record, String name, String value) {
        if (value != null) {
            record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
        }
    }
}
