package com.ET.SaleValidator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ET.SaleValidator.event.SaleRawDlqEvent;
import com.ET.SaleValidator.messaging.DlqRecoverer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.ObjectMapper;

class DlqRecovererTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @SuppressWarnings("unchecked")
    void wrapsFailedRecordInDlqEnvelopeWithSourceTopicAndCause() {
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        ConsumerRecord<String, String> failed = new ConsumerRecord<>("ventas-raw", 1, 42L, "sale-9", "{\"saleId\":\"sale-9\"}");
        failed.headers().add("X-Event-Id", "evt-9".getBytes(StandardCharsets.UTF_8));
        failed.headers().add("X-Correlation-Id", "corr-9".getBytes(StandardCharsets.UTF_8));

        new DlqRecoverer(kafkaTemplate, objectMapper, "ventas-raw-dlq").accept(
                failed,
                new ListenerExecutionFailedException("listener failed", new IllegalStateException("database is down"))
        );

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        ProducerRecord<String, String> sent = captor.getValue();
        assertThat(sent.topic()).isEqualTo("ventas-raw-dlq");
        assertThat(sent.key()).isEqualTo("sale-9");
        assertThat(new String(sent.headers().lastHeader("X-Event-Type").value())).isEqualTo(DlqRecoverer.EVENT_TYPE);

        SaleRawDlqEvent dlq = objectMapper.readValue(sent.value(), SaleRawDlqEvent.class);
        assertThat(dlq.eventId()).isEqualTo("evt-9");
        assertThat(dlq.correlationId()).isEqualTo("corr-9");
        assertThat(dlq.sourceTopic()).isEqualTo("ventas-raw");
        assertThat(dlq.rawPayload()).isEqualTo("{\"saleId\":\"sale-9\"}");
        assertThat(dlq.errors()).containsExactly("RETRY_EXHAUSTED: IllegalStateException: database is down");
    }

    @Test
    @SuppressWarnings("unchecked")
    void propagatesDlqPublishFailureSoTheRecordIsRetried() {
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        CompletableFuture<SendResult<String, String>> failedSend = new CompletableFuture<>();
        failedSend.completeExceptionally(new RuntimeException("broker offline"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(failedSend);

        DlqRecoverer recoverer = new DlqRecoverer(kafkaTemplate, objectMapper, "ventas-raw-dlq");
        ConsumerRecord<String, String> failed = new ConsumerRecord<>("ventas-raw", 0, 1L, "sale-1", "{}");

        assertThatThrownBy(() -> recoverer.accept(failed, new IllegalArgumentException("bad payload")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ventas-raw-dlq");
    }
}
