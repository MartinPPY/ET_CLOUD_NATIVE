package com.ET.Venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ET.Venta.config.AppOutboxProperties;
import com.ET.Venta.entity.OutboxEventEntity;
import com.ET.Venta.entity.OutboxStatus;
import com.ET.Venta.repository.OutboxEventRepository;
import com.ET.Venta.service.OutboxPublisherService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

class OutboxPublisherServiceTest {

    private OutboxEventRepository repo;
    private KafkaTemplate<String, String> kafkaTemplate;
    private AppOutboxProperties props;
    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        repo = mock(OutboxEventRepository.class);
        kafkaTemplate = mock(KafkaTemplate.class);
        props = new AppOutboxProperties();
        meterRegistry = new SimpleMeterRegistry();
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesPendingEventToVentasRawAndMarksPublished() {
        OutboxEventEntity pending = event("evt-101", "sale-101", OutboxStatus.PENDING, 0);
        dueEvents(pending);
        SendResult<String, String> sendResult = mock(SendResult.class);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(sendResult));

        publisher().publishPendingEvents();

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> sentRecord = recordCaptor.getValue();
        assertThat(sentRecord.topic()).isEqualTo("ventas-raw");
        assertThat(sentRecord.key()).isEqualTo("sale-101");
        assertThat(new String(sentRecord.headers().lastHeader("X-Event-Id").value())).isEqualTo("evt-101");
        assertThat(new String(sentRecord.headers().lastHeader("X-Correlation-Id").value())).isEqualTo("corr-101");
        assertThat(pending.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(pending.getPublishedAt()).isNotNull();
        assertThat(pending.getNextAttemptAt()).isNull();
        verify(repo).save(pending);
    }

    @Test
    void incrementsRetryKeepsPendingAndSchedulesBackoffWhenKafkaFails() {
        props.setMaxRetries(3);
        OutboxEventEntity pending = event("evt-102", "sale-102", OutboxStatus.PENDING, 0);
        dueEvents(pending);
        failSends();

        Instant before = Instant.now();
        publisher().publishPendingEvents();

        assertThat(pending.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(pending.getRetryCount()).isEqualTo(1);
        assertThat(pending.getLastError()).contains("Broker offline");
        assertThat(pending.getNextAttemptAt()).isAfterOrEqualTo(before.plus(props.getInitialBackoff()));
        assertThat(meterRegistry.get(OutboxPublisherService.FAILURE_COUNTER).counter().count()).isEqualTo(1.0);
        verify(repo).save(pending);
    }

    @Test
    void marksFailedAfterThresholdButKeepsRetryingWithMaxBackoff() {
        props.setMaxRetries(3);
        props.setMaxBackoff(Duration.ofSeconds(30));
        OutboxEventEntity failing = event("evt-103", "sale-103", OutboxStatus.PENDING, 9);
        dueEvents(failing);
        failSends();

        Instant before = Instant.now();
        publisher().publishPendingEvents();

        assertThat(failing.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(failing.getRetryCount()).isEqualTo(10);
        // Never given up: a next attempt is always scheduled, capped at maxBackoff.
        assertThat(failing.getNextAttemptAt())
                .isAfterOrEqualTo(before.plusSeconds(30))
                .isBefore(before.plusSeconds(31));
    }

    @Test
    @SuppressWarnings("unchecked")
    void republishesFailedEventOnceKafkaIsBack() {
        OutboxEventEntity failed = event("evt-104", "sale-104", OutboxStatus.FAILED, 7);
        dueEvents(failed);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        publisher().publishPendingEvents();

        assertThat(failed.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(failed.getLastError()).isNull();
    }

    @Test
    void backoffDoublesUpToTheMaximum() {
        props.setInitialBackoff(Duration.ofSeconds(2));
        props.setMaxBackoff(Duration.ofMinutes(5));
        OutboxPublisherService publisher = publisher();

        assertThat(publisher.backoffFor(1)).isEqualTo(Duration.ofSeconds(2));
        assertThat(publisher.backoffFor(2)).isEqualTo(Duration.ofSeconds(4));
        assertThat(publisher.backoffFor(5)).isEqualTo(Duration.ofSeconds(32));
        assertThat(publisher.backoffFor(9)).isEqualTo(Duration.ofMinutes(5));
        assertThat(publisher.backoffFor(1000)).isEqualTo(Duration.ofMinutes(5));
    }

    private OutboxPublisherService publisher() {
        return new OutboxPublisherService(repo, kafkaTemplate, props, meterRegistry);
    }

    private void dueEvents(OutboxEventEntity... events) {
        when(repo.findDueForPublishing(anyCollection(), any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(events));
    }

    @SuppressWarnings("unchecked")
    private void failSends() {
        CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("Broker offline"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(failed);
    }

    private static OutboxEventEntity event(String id, String saleId, OutboxStatus status, int retryCount) {
        return OutboxEventEntity.builder()
                .id(id)
                .aggregateType("SALE")
                .aggregateId(saleId)
                .eventType("SALE_CREATED")
                .topic("ventas-raw")
                .correlationId("corr-" + saleId.substring(saleId.indexOf('-') + 1))
                .payload("{\"saleId\":\"" + saleId + "\"}")
                .status(status)
                .retryCount(retryCount)
                .createdAt(Instant.now())
                .build();
    }
}
