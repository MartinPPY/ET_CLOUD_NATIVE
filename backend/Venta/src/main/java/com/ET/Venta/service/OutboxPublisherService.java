package com.ET.Venta.service;

import com.ET.Venta.config.AppOutboxProperties;
import com.ET.Venta.entity.OutboxEventEntity;
import com.ET.Venta.entity.OutboxStatus;
import com.ET.Venta.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Publishes the outbox to Kafka. A failed publish is retried with exponential backoff
 * (initialBackoff * 2^(attempt-1), capped at maxBackoff) and never given up: after maxRetries the event
 * is marked FAILED and alerted, but it keeps being retried with the maximum backoff, so a long broker
 * outage cannot leave a sale PENDING forever. The event id (X-Event-Id) never changes between attempts,
 * so SaleProcessor deduplicates a resend and no sale is counted twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisherService {

    public static final String FAILURE_COUNTER = "outbox.publish.failures";

    private static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    private static final String HEADER_EVENT_ID = "X-Event-Id";
    private static final String HEADER_EVENT_TYPE = "X-Event-Type";
    private static final long SEND_TIMEOUT_SECONDS = 10L;
    private static final List<OutboxStatus> PUBLISHABLE = List.of(OutboxStatus.PENDING, OutboxStatus.FAILED);

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final AppOutboxProperties outboxProperties;
    private final MeterRegistry meterRegistry;

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:2000}")
    public void publishPendingEvents() {
        int batchLimit = Math.max(1, outboxProperties.getBatchSize());
        List<OutboxEventEntity> dueEvents = outboxEventRepository.findDueForPublishing(
                PUBLISHABLE,
                Instant.now(),
                PageRequest.of(0, batchLimit)
        );

        for (OutboxEventEntity event : dueEvents) {
            publishSingleEvent(event);
        }
    }

    /** Delay before the given attempt (1-based): initialBackoff * 2^(attempt-1), capped at maxBackoff. */
    public Duration backoffFor(int attempt) {
        Duration initial = outboxProperties.getInitialBackoff();
        Duration max = outboxProperties.getMaxBackoff();
        int exponent = Math.max(0, Math.min(attempt - 1, 30));
        Duration delay = initial.multipliedBy(1L << exponent);
        return delay.compareTo(max) > 0 ? max : delay;
    }

    private void publishSingleEvent(OutboxEventEntity event) {
        try {
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    event.getTopic(),
                    event.getAggregateId(),
                    event.getPayload()
            );
            addHeader(record, HEADER_EVENT_ID, event.getId());
            addHeader(record, HEADER_CORRELATION_ID, event.getCorrelationId());
            addHeader(record, HEADER_EVENT_TYPE, event.getEventType());

            kafkaTemplate.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (event.getStatus() == OutboxStatus.FAILED) {
                log.info("Outbox event id={} published after {} failed attempts", event.getId(), event.getRetryCount());
            }
            event.setStatus(OutboxStatus.PUBLISHED);
            event.setPublishedAt(Instant.now());
            event.setNextAttemptAt(null);
            event.setLastError(null);
            outboxEventRepository.save(event);

            log.debug("Published outbox event id={} aggregateId={} topic={}",
                    event.getId(), event.getAggregateId(), event.getTopic());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            recordPublishFailure(event, ex);
        } catch (Exception ex) {
            recordPublishFailure(event, ex);
        }
    }

    private void recordPublishFailure(OutboxEventEntity event, Exception ex) {
        int attempt = event.getRetryCount() + 1;
        Duration delay = backoffFor(attempt);
        event.setRetryCount(attempt);
        event.setLastError(extractErrorMessage(ex));
        event.setNextAttemptAt(Instant.now().plus(delay));

        Counter.builder(FAILURE_COUNTER)
                .description("Failed attempts to publish an outbox event to Kafka")
                .tag("topic", String.valueOf(event.getTopic()))
                .register(meterRegistry)
                .increment();

        if (attempt >= outboxProperties.getMaxRetries()) {
            event.setStatus(OutboxStatus.FAILED);
            log.error("Outbox event id={} failed {} times (threshold {}); retrying again in {}: {}",
                    event.getId(), attempt, outboxProperties.getMaxRetries(), delay, event.getLastError());
        } else {
            log.warn("Failed to publish outbox event id={} (attempt {}/{}), retrying in {}: {}",
                    event.getId(), attempt, outboxProperties.getMaxRetries(), delay, event.getLastError());
        }

        outboxEventRepository.save(event);
    }

    private void addHeader(ProducerRecord<String, String> record, String name, String value) {
        if (value != null) {
            record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
        }
    }

    private String extractErrorMessage(Exception ex) {
        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
        String message = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }
}
