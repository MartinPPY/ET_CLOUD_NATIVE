package com.ET.SaleProcessor.streams;

import com.ET.SaleProcessor.config.AppProcessorProperties;
import com.ET.SaleProcessor.event.SaleAggregatedEvent;
import com.ET.SaleProcessor.event.SaleOutcomeEnvelope;
import com.ET.SaleProcessor.event.SaleProcessedEvent;
import com.ET.SaleProcessor.event.SaleProcessedItemEvent;
import com.ET.SaleProcessor.event.SaleValidatedEvent;
import com.ET.SaleProcessor.event.StoreWindowAccumulator;
import com.ET.SaleProcessor.service.SaleBusinessRulesService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.Repartitioned;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.apache.kafka.streams.kstream.Windowed;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.state.StoreBuilder;
import org.apache.kafka.streams.state.Stores;
import org.apache.kafka.streams.state.WindowStore;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class SaleBusinessTopology {

    public static final String DEDUP_STORE_NAME = "processed-event-ids-store";
    public static final String WINDOW_AGG_STORE_NAME = "store-window-aggregates-store";

    private final AppProcessorProperties properties;
    private final SaleBusinessRulesService businessRulesService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public KStream<String, String> buildTopology(StreamsBuilder streamsBuilder) {
        StoreBuilder<KeyValueStore<String, String>> dedupStoreBuilder = Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(DEDUP_STORE_NAME),
                Serdes.String(),
                Serdes.String()
        );
        streamsBuilder.addStateStore(dedupStoreBuilder);

        Consumed<String, String> consumed = Consumed.with(Serdes.String(), Serdes.String())
                .withTimestampExtractor(new SaleEventTimeExtractor(objectMapper));

        KStream<String, String> validatedStream = streamsBuilder.stream(
                properties.getTopics().getSalesValidated(),
                consumed
        );

        KStream<String, String> outcomeStream = validatedStream
                .selectKey(this::extractEventIdKey, Named.as("key-by-event-id"))
                .repartition(Repartitioned.with(Serdes.String(), Serdes.String()).withName("sales-by-event-id"))
                .process(
                        () -> new SaleDeduplicationProcessor(DEDUP_STORE_NAME, businessRulesService, objectMapper, clock),
                        Named.as("deduplicate-and-process-sale"),
                        DEDUP_STORE_NAME
                );

        outcomeStream
                .filter((key, value) -> isRejected(value), Named.as("filter-rejected-sales"))
                .map((key, value) -> toRejectedRecord(key, value), Named.as("map-rejected-sale"))
                .to(properties.getTopics().getSalesRejected(), Produced.with(Serdes.String(), Serdes.String()));

        KStream<String, String> processedStream = outcomeStream
                .filter((key, value) -> isProcessed(value), Named.as("filter-processed-sales"))
                .map((key, value) -> toProcessedRecord(key, value), Named.as("map-processed-sale"));

        processedStream.to(
                properties.getTopics().getSalesProcessed(),
                Produced.with(Serdes.String(), Serdes.String())
        );

        // Explicit repartition by storeId so that the late-event observer and the window aggregation share
        // the same sub-topology (and therefore the same stream time). processValues/filter/mapValues keep
        // the key, so groupByKey does not repartition again.
        KStream<String, WindowedSale> observedStream = processedStream
                .selectKey((saleId, payload) -> extractStoreId(payload), Named.as("key-by-store-id"))
                .repartition(Repartitioned.with(Serdes.String(), Serdes.String()).withName("sales-by-store-id"))
                .processValues(
                        () -> new LateEventObserverProcessor(
                                properties.getWindowSize(),
                                properties.getWindowGrace(),
                                properties.getTopics().getSalesProcessed(),
                                objectMapper,
                                meterRegistry,
                                clock
                        ),
                        Named.as("observe-late-sales")
                );

        // Beyond the grace period: reported in the DLQ instead of being dropped silently.
        observedStream
                .filter((storeId, sale) -> sale.late(), Named.as("filter-late-sales"))
                .mapValues(WindowedSale::payload, Named.as("map-late-sale-dlq"))
                .to(properties.getTopics().getSalesRawDlq(), Produced.with(Serdes.String(), Serdes.String()));

        observedStream
                .filter((storeId, sale) -> !sale.late(), Named.as("filter-on-time-sales"))
                .mapValues(WindowedSale::payload, Named.as("map-on-time-sale"))
                .groupByKey(Grouped.with(Serdes.String(), Serdes.String()))
                .windowedBy(TimeWindows.ofSizeAndGrace(properties.getWindowSize(), properties.getWindowGrace()))
                .aggregate(
                        this::emptyAccumulatorJson,
                        this::accumulateStoreSale,
                        Named.as("aggregate-store-window"),
                        Materialized.<String, String, WindowStore<Bytes, byte[]>>as(WINDOW_AGG_STORE_NAME)
                                .withKeySerde(Serdes.String())
                                .withValueSerde(Serdes.String())
                )
                .toStream(Named.as("store-window-to-stream"))
                .map(this::toAggregatedRecord, Named.as("map-sale-aggregated-event"))
                .to(properties.getTopics().getSalesAggregated(), Produced.with(Serdes.String(), Serdes.String()));

        return validatedStream;
    }

    private String extractEventIdKey(String currentKey, String payload) {
        if (payload != null && !payload.isBlank()) {
            try {
                SaleValidatedEvent event = objectMapper.readValue(payload, SaleValidatedEvent.class);
                if (event != null && event.eventId() != null && !event.eventId().isBlank()) {
                    return event.eventId().trim();
                }
            } catch (JacksonException ex) {
                log.warn("Could not extract eventId from validated payload; keeping key={}", currentKey);
            }
        }
        return currentKey != null ? currentKey : "unknown";
    }

    private boolean isProcessed(String envelopeJson) {
        SaleOutcomeEnvelope envelope = parseEnvelope(envelopeJson);
        return envelope != null && envelope.isProcessed();
    }

    private boolean isRejected(String envelopeJson) {
        SaleOutcomeEnvelope envelope = parseEnvelope(envelopeJson);
        return envelope != null && envelope.isRejected();
    }

    private KeyValue<String, String> toProcessedRecord(String currentKey, String envelopeJson) {
        SaleOutcomeEnvelope envelope = parseEnvelope(envelopeJson);
        SaleProcessedEvent processed = envelope.processedEvent();
        String key = processed.saleId() != null ? processed.saleId() : currentKey;
        return KeyValue.pair(key, objectMapper.writeValueAsString(processed));
    }

    private KeyValue<String, String> toRejectedRecord(String currentKey, String envelopeJson) {
        SaleOutcomeEnvelope envelope = parseEnvelope(envelopeJson);
        String key = envelope.rejectedEvent().saleId() != null ? envelope.rejectedEvent().saleId() : currentKey;
        return KeyValue.pair(key, objectMapper.writeValueAsString(envelope.rejectedEvent()));
    }

    private String extractStoreId(String processedJson) {
        SaleProcessedEvent processed = objectMapper.readValue(processedJson, SaleProcessedEvent.class);
        return processed.storeId() != null ? processed.storeId() : "unknown-store";
    }

    private String emptyAccumulatorJson() {
        return objectMapper.writeValueAsString(StoreWindowAccumulator.empty());
    }

    private String accumulateStoreSale(String storeId, String processedJson, String currentAccumulatorJson) {
        SaleProcessedEvent sale = objectMapper.readValue(processedJson, SaleProcessedEvent.class);
        StoreWindowAccumulator accumulator = objectMapper.readValue(currentAccumulatorJson, StoreWindowAccumulator.class);

        long units = sale.items() == null
                ? 0L
                : sale.items().stream()
                        .mapToLong(this::safeQuantity)
                        .sum();
        long amount = sale.total() != null ? sale.total().longValue() : 0L;

        StoreWindowAccumulator updated = accumulator.add(units, amount, sale.eventTime());
        return objectMapper.writeValueAsString(updated);
    }

    private KeyValue<String, String> toAggregatedRecord(Windowed<String> windowedStoreId, String accumulatorJson) {
        StoreWindowAccumulator accumulator = objectMapper.readValue(accumulatorJson, StoreWindowAccumulator.class);
        SaleAggregatedEvent aggregatedEvent = new SaleAggregatedEvent(
                windowedStoreId.key(),
                windowedStoreId.window().startTime(),
                windowedStoreId.window().endTime(),
                accumulator.salesCount(),
                accumulator.totalUnits(),
                accumulator.totalAmount(),
                accumulator.lastEventTime(),
                Instant.now(clock)
        );
        return KeyValue.pair(windowedStoreId.key(), objectMapper.writeValueAsString(aggregatedEvent));
    }

    private long safeQuantity(SaleProcessedItemEvent item) {
        return item != null && item.quantity() != null ? item.quantity().longValue() : 0L;
    }

    private SaleOutcomeEnvelope parseEnvelope(String envelopeJson) {
        if (envelopeJson == null || envelopeJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(envelopeJson, SaleOutcomeEnvelope.class);
        } catch (JacksonException ex) {
            log.error("Failed to parse SaleOutcomeEnvelope: {}", envelopeJson, ex);
            return null;
        }
    }
}
