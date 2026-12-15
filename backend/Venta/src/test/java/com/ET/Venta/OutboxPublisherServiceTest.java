package com.ET.Venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ET.Venta.config.AppOutboxProperties;
import com.ET.Venta.entity.OutboxEventEntity;
import com.ET.Venta.entity.OutboxStatus;
import com.ET.Venta.repository.OutboxEventRepository;
import com.ET.Venta.service.OutboxPublisherService;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

class OutboxPublisherServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void publishesPendingEventToVentasRawAndMarksPublished() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        AppOutboxProperties props = new AppOutboxProperties();

        OutboxEventEntity pending = OutboxEventEntity.builder()
                .id("evt-101")
                .aggregateType("SALE")
                .aggregateId("sale-101")
                .eventType("SALE_CREATED")
                .topic("ventas-raw")
                .correlationId("corr-101")
                .payload("{\"saleId\":\"sale-101\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createdAt(Instant.now())
                .build();

        when(repo.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING)).thenReturn(List.of(pending));
        SendResult<String, String> sendResult = mock(SendResult.class);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(sendResult));

        OutboxPublisherService publisher = new OutboxPublisherService(repo, kafkaTemplate, props);
        publisher.publishPendingEvents();

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> sentRecord = recordCaptor.getValue();
        assertThat(sentRecord.topic()).isEqualTo("ventas-raw");
        assertThat(sentRecord.key()).isEqualTo("sale-101");
        assertThat(new String(sentRecord.headers().lastHeader("X-Event-Id").value())).isEqualTo("evt-101");
        assertThat(new String(sentRecord.headers().lastHeader("X-Correlation-Id").value())).isEqualTo("corr-101");
        assertThat(pending.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(pending.getPublishedAt()).isNotNull();
        verify(repo).save(pending);
    }

    @Test
    @SuppressWarnings("unchecked")
    void incrementsRetryAndKeepsPendingWhenKafkaFails() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        AppOutboxProperties props = new AppOutboxProperties();
        props.setMaxRetries(3);

        OutboxEventEntity pending = OutboxEventEntity.builder()
                .id("evt-102")
                .aggregateType("SALE")
                .aggregateId("sale-102")
                .eventType("SALE_CREATED")
                .topic("ventas-raw")
                .correlationId("corr-102")
                .payload("{\"saleId\":\"sale-102\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createdAt(Instant.now())
                .build();

        when(repo.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING)).thenReturn(List.of(pending));
        CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("Broker offline"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(failed);

        OutboxPublisherService publisher = new OutboxPublisherService(repo, kafkaTemplate, props);
        publisher.publishPendingEvents();

        assertThat(pending.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(pending.getRetryCount()).isEqualTo(1);
        assertThat(pending.getLastError()).contains("Broker offline");
        verify(repo).save(pending);
    }
}
