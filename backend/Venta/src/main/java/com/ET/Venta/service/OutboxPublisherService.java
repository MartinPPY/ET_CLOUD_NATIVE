package com.ET.Venta.service;

import com.ET.Venta.config.AppOutboxProperties;
import com.ET.Venta.entity.OutboxEventEntity;
import com.ET.Venta.entity.OutboxStatus;
import com.ET.Venta.repository.OutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisherService {

    private static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    private static final String HEADER_EVENT_ID = "X-Event-Id";
    private static final String HEADER_EVENT_TYPE = "X-Event-Type";
    private static final long SEND_TIMEOUT_SECONDS = 10L;

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final AppOutboxProperties outboxProperties;

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:2000}")
    public void publishPendingEvents() {
        List<OutboxEventEntity> pendingEvents = outboxEventRepository
                .findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);

        if (pendingEvents.isEmpty()) {
            return;
        }

        int batchLimit = Math.max(1, outboxProperties.getBatchSize());
        int processed = 0;
        for (OutboxEventEntity event : pendingEvents) {
            if (processed >= batchLimit) {
                break;
            }
            publishSingleEvent(event);
            processed++;
        }
    }

    private void publishSingleEvent(OutboxEventEntity event) {
        try {
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    event.getTopic(),
                    event.getAggregateId(),
                    event.getPayload()
            );
            if (event.getId() != null) {
                record.headers().add(new RecordHeader(
                        HEADER_EVENT_ID,
                        event.getId().getBytes(StandardCharsets.UTF_8)
                ));
            }
            if (event.getCorrelationId() != null) {
                record.headers().add(new RecordHeader(
                        HEADER_CORRELATION_ID,
                        event.getCorrelationId().getBytes(StandardCharsets.UTF_8)
                ));
            }
            if (event.getEventType() != null) {
                record.headers().add(new RecordHeader(
                        HEADER_EVENT_TYPE,
                        event.getEventType().getBytes(StandardCharsets.UTF_8)
                ));
            }

            kafkaTemplate.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            event.setStatus(OutboxStatus.PUBLISHED);
            event.setPublishedAt(Instant.now());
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
        int nextRetryCount = event.getRetryCount() + 1;
        event.setRetryCount(nextRetryCount);
        event.setLastError(extractErrorMessage(ex));

        if (nextRetryCount >= outboxProperties.getMaxRetries()) {
            event.setStatus(OutboxStatus.FAILED);
            log.error("Outbox event id={} exceeded max retries ({}) and was marked FAILED",
                    event.getId(), outboxProperties.getMaxRetries(), ex);
        } else {
            log.warn("Failed to publish outbox event id={} (attempt {}/{}): {}",
                    event.getId(), nextRetryCount, outboxProperties.getMaxRetries(), event.getLastError());
        }

        outboxEventRepository.save(event);
    }

    private String extractErrorMessage(Exception ex) {
        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
        String message = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }
}
