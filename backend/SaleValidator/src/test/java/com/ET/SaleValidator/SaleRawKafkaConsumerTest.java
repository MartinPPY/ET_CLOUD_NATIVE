package com.ET.SaleValidator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ET.SaleValidator.config.AppValidatorProperties;
import com.ET.SaleValidator.messaging.SaleRawKafkaConsumer;
import com.ET.SaleValidator.service.SaleValidationService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.ObjectMapper;

class SaleRawKafkaConsumerTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-14T02:00:00Z");

    private KafkaTemplate<String, String> kafkaTemplate;
    private SaleRawKafkaConsumer consumer;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafkaTemplate = mock(KafkaTemplate.class);
        SendResult<String, String> sendResult = mock(SendResult.class);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(sendResult));

        ObjectMapper objectMapper = new ObjectMapper();
        AppValidatorProperties properties = new AppValidatorProperties();
        SaleValidationService validationService = new SaleValidationService(
                objectMapper,
                properties,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        consumer = new SaleRawKafkaConsumer(validationService, kafkaTemplate, properties, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void routesValidSaleToVentasValidadasWithHeaders() {
        String payload = """
                {
                  "eventId": "evt-10",
                  "saleId": "sale-10",
                  "correlationId": "corr-10",
                  "storeId": "store-scl-01",
                  "eventTime": "2026-12-14T01:59:50Z",
                  "items": [
                    { "productId": "p-001", "productName": "Teclado mecánico", "quantity": 2, "unitPrice": 45990 }
                  ]
                }
                """;
        ConsumerRecord<String, String> record = new ConsumerRecord<>("ventas-raw", 0, 0L, "sale-10", payload);

        consumer.onSaleRaw(record);

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, times(1)).send(captor.capture());

        ProducerRecord<String, String> sent = captor.getValue();
        assertThat(sent.topic()).isEqualTo("ventas-validadas");
        assertThat(sent.key()).isEqualTo("sale-10");
        assertThat(new String(sent.headers().lastHeader("X-Event-Id").value(), StandardCharsets.UTF_8))
                .isEqualTo("evt-10");
        assertThat(new String(sent.headers().lastHeader("X-Correlation-Id").value(), StandardCharsets.UTF_8))
                .isEqualTo("corr-10");
        assertThat(sent.value()).doesNotContain("\"total\"");
    }

    @Test
    @SuppressWarnings("unchecked")
    void routesInvalidSaleToBothDlqAndVentasRechazadas() {
        String payload = """
                {
                  "eventId": "evt-bad",
                  "saleId": "sale-bad",
                  "correlationId": "corr-bad",
                  "storeId": "store-scl-01",
                  "eventTime": "2026-12-14T01:59:50Z",
                  "items": [
                    { "productId": "p-999", "productName": "Inválido", "quantity": 1, "unitPrice": 0 }
                  ]
                }
                """;
        ConsumerRecord<String, String> record = new ConsumerRecord<>("ventas-raw", 0, 1L, "sale-bad", payload);

        consumer.onSaleRaw(record);

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, times(2)).send(captor.capture());

        List<ProducerRecord<String, String>> sentRecords = captor.getAllValues();
        assertThat(sentRecords.get(0).topic()).isEqualTo("ventas-raw-dlq");
        assertThat(sentRecords.get(0).key()).isEqualTo("sale-bad");
        assertThat(sentRecords.get(1).topic()).isEqualTo("ventas-rechazadas");
        assertThat(sentRecords.get(1).key()).isEqualTo("sale-bad");
        assertThat(sentRecords.get(1).value()).contains("sale-bad").contains("p-999");
    }
}
