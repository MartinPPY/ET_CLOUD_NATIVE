package com.ET.SaleProcessor.streams;

import com.ET.SaleProcessor.event.IdempotencyRecord;
import com.ET.SaleProcessor.event.SaleOutcomeEnvelope;
import com.ET.SaleProcessor.event.SaleValidatedEvent;
import com.ET.SaleProcessor.service.SaleBusinessRulesService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.KeyValueStore;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Slf4j
public class SaleDeduplicationProcessor implements Processor<String, String, String, String> {

    private static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    private static final String HEADER_EVENT_ID = "X-Event-Id";

    private final String storeName;
    private final SaleBusinessRulesService businessRulesService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    private ProcessorContext<String, String> context;
    private KeyValueStore<String, String> processedEventStore;

    public SaleDeduplicationProcessor(
            String storeName,
            SaleBusinessRulesService businessRulesService,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.storeName = storeName;
        this.businessRulesService = businessRulesService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public void init(ProcessorContext<String, String> context) {
        this.context = context;
        this.processedEventStore = context.getStateStore(storeName);
    }

    @Override
    public void process(Record<String, String> record) {
        if (record == null || record.value() == null || record.value().isBlank()) {
            return;
        }

        SaleValidatedEvent event;
        try {
            event = objectMapper.readValue(record.value(), SaleValidatedEvent.class);
        } catch (JacksonException ex) {
            log.error("Failed to deserialize SaleValidatedEvent payload: {}", record.value(), ex);
            return;
        }

        if (event == null) {
            return;
        }

        String dedupKey = hasText(event.eventId()) ? event.eventId().trim() : record.key();
        if (!hasText(dedupKey)) {
            log.warn("Skipping validated sale without eventId or record key: saleId={}", event.saleId());
            return;
        }

        String existing = processedEventStore.get(dedupKey);
        if (existing != null) {
            log.info("Duplicate eventId={} detected for saleId={}; skipping reprocessing", dedupKey, event.saleId());
            return;
        }

        SaleOutcomeEnvelope outcome = businessRulesService.process(event);
        IdempotencyRecord idempotencyRecord = new IdempotencyRecord(
                dedupKey,
                event.saleId(),
                outcome.outcomeType(),
                Instant.now(clock)
        );
        processedEventStore.put(dedupKey, objectMapper.writeValueAsString(idempotencyRecord));

        long forwardTimestamp = event.eventTime() != null
                ? event.eventTime().toEpochMilli()
                : record.timestamp();

        Headers headers = copyAndEnrichHeaders(record.headers(), outcome.correlationId(), dedupKey);
        String outcomeKey = hasText(outcome.saleId()) ? outcome.saleId() : dedupKey;
        String outcomeJson = objectMapper.writeValueAsString(outcome);

        context.forward(new Record<>(outcomeKey, outcomeJson, forwardTimestamp, headers));
    }

    private Headers copyAndEnrichHeaders(Headers source, String correlationId, String eventId) {
        RecordHeaders target = new RecordHeaders();
        if (source != null) {
            source.forEach(header -> target.add(header.key(), header.value()));
        }
        if (hasText(correlationId) && target.lastHeader(HEADER_CORRELATION_ID) == null) {
            target.add(HEADER_CORRELATION_ID, correlationId.getBytes(StandardCharsets.UTF_8));
        }
        if (hasText(eventId) && target.lastHeader(HEADER_EVENT_ID) == null) {
            target.add(HEADER_EVENT_ID, eventId.getBytes(StandardCharsets.UTF_8));
        }
        return target;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
