package com.ET.Venta.messaging;

import com.ET.Venta.event.SaleProcessedEvent;
import com.ET.Venta.event.SaleRejectedEvent;
import com.ET.Venta.service.SaleResultService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class SaleResultKafkaConsumer {

    private final ObjectMapper objectMapper;
    private final SaleResultService saleResultService;

    @KafkaListener(
            topics = "${app.kafka.topics.sales-processed:ventas-procesadas}",
            groupId = "${spring.kafka.consumer.group-id:ms-crud-sales}"
    )
    public void onSaleProcessed(String payload) {
        try {
            SaleProcessedEvent event = objectMapper.readValue(payload, SaleProcessedEvent.class);
            saleResultService.handleProcessedSale(event, payload);
        } catch (JacksonException ex) {
            // Not retryable: the error handler sends it straight to ventas-raw-dlq.
            throw new IllegalArgumentException("Malformed processed sale payload: " + ex.getOriginalMessage(), ex);
        }
    }

    @KafkaListener(
            topics = "${app.kafka.topics.sales-rejected:ventas-rechazadas}",
            groupId = "${spring.kafka.consumer.group-id:ms-crud-sales}"
    )
    public void onSaleRejected(String payload) {
        try {
            SaleRejectedEvent event = objectMapper.readValue(payload, SaleRejectedEvent.class);
            saleResultService.handleRejectedSale(event, payload);
        } catch (JacksonException ex) {
            // Not retryable: the error handler sends it straight to ventas-raw-dlq.
            throw new IllegalArgumentException("Malformed rejected sale payload: " + ex.getOriginalMessage(), ex);
        }
    }
}
