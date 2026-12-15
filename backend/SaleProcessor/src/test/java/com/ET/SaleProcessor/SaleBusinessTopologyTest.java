package com.ET.SaleProcessor;

import static org.assertj.core.api.Assertions.assertThat;

import com.ET.SaleProcessor.config.AppProcessorProperties;
import com.ET.SaleProcessor.event.IdempotencyRecord;
import com.ET.SaleProcessor.event.SaleAggregatedEvent;
import com.ET.SaleProcessor.event.SaleProcessedEvent;
import com.ET.SaleProcessor.event.SaleRawDlqEvent;
import com.ET.SaleProcessor.event.SaleRejectedEvent;
import com.ET.SaleProcessor.event.SaleValidatedEvent;
import com.ET.SaleProcessor.event.SaleValidatedItemEvent;
import com.ET.SaleProcessor.service.SaleBusinessRulesService;
import com.ET.SaleProcessor.streams.LateEventObserverProcessor;
import com.ET.SaleProcessor.streams.SaleBusinessTopology;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Properties;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.Topology;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.state.KeyValueStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SaleBusinessTopologyTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-14T02:05:00Z");

    private ObjectMapper objectMapper;
    private TopologyTestDriver testDriver;
    private TestInputTopic<String, String> validatedTopic;
    private TestOutputTopic<String, String> processedTopic;
    private TestOutputTopic<String, String> rejectedTopic;
    private TestOutputTopic<String, String> aggregatedTopic;
    private TestOutputTopic<String, String> dlqTopic;
    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

        AppProcessorProperties properties = new AppProcessorProperties();
        properties.setWindowSize(Duration.ofMinutes(1));
        properties.setWindowGrace(Duration.ofSeconds(15));
        properties.setMaxItemQuantity(10);
        properties.setMaxSaleTotal(1_000_000);

        SaleBusinessRulesService businessRulesService = new SaleBusinessRulesService(properties, clock);
        SaleBusinessTopology businessTopology = new SaleBusinessTopology(
                properties,
                businessRulesService,
                objectMapper,
                clock,
                meterRegistry = new SimpleMeterRegistry()
        );

        StreamsBuilder builder = new StreamsBuilder();
        businessTopology.buildTopology(builder);
        Topology topology = builder.build();

        Properties streamProps = new Properties();
        streamProps.put(StreamsConfig.APPLICATION_ID_CONFIG, "sale-processor-test");
        streamProps.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        streamProps.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class.getName());
        streamProps.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.StringSerde.class.getName());
        streamProps.put(StreamsConfig.STATESTORE_CACHE_MAX_BYTES_CONFIG, 0L);
        streamProps.put(StreamsConfig.PROCESSING_GUARANTEE_CONFIG, StreamsConfig.EXACTLY_ONCE_V2);

        testDriver = new TopologyTestDriver(topology, streamProps);
        validatedTopic = testDriver.createInputTopic(
                "ventas-validadas",
                Serdes.String().serializer(),
                Serdes.String().serializer()
        );
        processedTopic = testDriver.createOutputTopic(
                "ventas-procesadas",
                Serdes.String().deserializer(),
                Serdes.String().deserializer()
        );
        rejectedTopic = testDriver.createOutputTopic(
                "ventas-rechazadas",
                Serdes.String().deserializer(),
                Serdes.String().deserializer()
        );
        aggregatedTopic = testDriver.createOutputTopic(
                "ventas-agregadas",
                Serdes.String().deserializer(),
                Serdes.String().deserializer()
        );
        dlqTopic = testDriver.createOutputTopic(
                "ventas-raw-dlq",
                Serdes.String().deserializer(),
                Serdes.String().deserializer()
        );
    }

    @AfterEach
    void tearDown() {
        if (testDriver != null) {
            testDriver.close();
        }
    }

    @Test
    void processesValidSaleCalculatesTotalAndPublishesWindowAggregateByEventTime() {
        SaleValidatedEvent input = new SaleValidatedEvent(
                "evt-100",
                "sale-100",
                "corr-100",
                "store-scl-01",
                Instant.parse("2026-12-14T02:01:15Z"),
                Instant.parse("2026-12-14T02:01:16Z"),
                List.of(
                        new SaleValidatedItemEvent("p-001", "Teclado mecánico", 2, 45990),
                        new SaleValidatedItemEvent("p-002", "Mouse ergonómico", 1, 19990)
                )
        );

        validatedTopic.pipeInput("sale-100", objectMapper.writeValueAsString(input));

        assertThat(rejectedTopic.isEmpty()).isTrue();
        KeyValue<String, String> processedRecord = processedTopic.readKeyValue();
        assertThat(processedRecord.key).isEqualTo("sale-100");

        SaleProcessedEvent processed = objectMapper.readValue(processedRecord.value, SaleProcessedEvent.class);
        assertThat(processed.eventId()).isEqualTo("evt-100");
        assertThat(processed.saleId()).isEqualTo("sale-100");
        assertThat(processed.correlationId()).isEqualTo("corr-100");
        assertThat(processed.total()).isEqualTo(111970);
        assertThat(processed.items()).hasSize(2);
        assertThat(processed.items().get(0).lineTotal()).isEqualTo(91980);
        assertThat(processed.processedAt()).isEqualTo(FIXED_NOW);

        KeyValue<String, String> aggRecord = aggregatedTopic.readKeyValue();
        assertThat(aggRecord.key).isEqualTo("store-scl-01");
        SaleAggregatedEvent aggregated = objectMapper.readValue(aggRecord.value, SaleAggregatedEvent.class);
        assertThat(aggregated.storeId()).isEqualTo("store-scl-01");
        assertThat(aggregated.windowStart()).isEqualTo(Instant.parse("2026-12-14T02:01:00Z"));
        assertThat(aggregated.windowEnd()).isEqualTo(Instant.parse("2026-12-14T02:02:00Z"));
        assertThat(aggregated.salesCount()).isEqualTo(1L);
        assertThat(aggregated.totalUnits()).isEqualTo(3L);
        assertThat(aggregated.totalAmount()).isEqualTo(111970L);
        assertThat(aggregated.lastEventTime()).isEqualTo(Instant.parse("2026-12-14T02:01:15Z"));

        KeyValueStore<String, String> dedupStore = testDriver.getKeyValueStore(SaleBusinessTopology.DEDUP_STORE_NAME);
        IdempotencyRecord stored = objectMapper.readValue(dedupStore.get("evt-100"), IdempotencyRecord.class);
        assertThat(stored.saleId()).isEqualTo("sale-100");
        assertThat(stored.outcomeType()).isEqualTo("PROCESSED");
    }

    @Test
    void deduplicatesDuplicateEventIdWithoutDoubleProcessingOrDoubleAggregation() {
        SaleValidatedEvent input = new SaleValidatedEvent(
                "evt-dup-1",
                "sale-dup-1",
                "corr-dup-1",
                "store-scl-01",
                Instant.parse("2026-12-14T02:01:20Z"),
                Instant.parse("2026-12-14T02:01:21Z"),
                List.of(new SaleValidatedItemEvent("p-001", "Teclado mecánico", 1, 45990))
        );
        String json = objectMapper.writeValueAsString(input);

        validatedTopic.pipeInput("sale-dup-1", json);
        validatedTopic.pipeInput("sale-dup-1", json);

        assertThat(processedTopic.readValuesToList()).hasSize(1);
        assertThat(aggregatedTopic.readValuesToList()).hasSize(1);
        assertThat(rejectedTopic.isEmpty()).isTrue();
    }

    @Test
    void aggregatesMultipleSalesByStoreAndEventTimeWindow() {
        SaleValidatedEvent first = new SaleValidatedEvent(
                "evt-w1",
                "sale-w1",
                "corr-w1",
                "store-scl-01",
                Instant.parse("2026-12-14T02:02:10Z"),
                Instant.parse("2026-12-14T02:02:11Z"),
                List.of(new SaleValidatedItemEvent("p-001", "Teclado", 1, 10000))
        );
        SaleValidatedEvent secondSameWindow = new SaleValidatedEvent(
                "evt-w2",
                "sale-w2",
                "corr-w2",
                "store-scl-01",
                Instant.parse("2026-12-14T02:02:45Z"),
                Instant.parse("2026-12-14T02:02:46Z"),
                List.of(new SaleValidatedItemEvent("p-002", "Mouse", 2, 15000))
        );
        SaleValidatedEvent thirdNextWindow = new SaleValidatedEvent(
                "evt-w3",
                "sale-w3",
                "corr-w3",
                "store-scl-01",
                Instant.parse("2026-12-14T02:03:05Z"),
                Instant.parse("2026-12-14T02:03:06Z"),
                List.of(new SaleValidatedItemEvent("p-003", "Monitor", 1, 50000))
        );

        validatedTopic.pipeInput("sale-w1", objectMapper.writeValueAsString(first));
        validatedTopic.pipeInput("sale-w2", objectMapper.writeValueAsString(secondSameWindow));
        validatedTopic.pipeInput("sale-w3", objectMapper.writeValueAsString(thirdNextWindow));

        assertThat(processedTopic.readValuesToList()).hasSize(3);

        List<SaleAggregatedEvent> aggregates = aggregatedTopic.readValuesToList().stream()
                .map(json -> objectMapper.readValue(json, SaleAggregatedEvent.class))
                .toList();

        assertThat(aggregates).hasSize(3);
        SaleAggregatedEvent secondAgg = aggregates.get(1);
        assertThat(secondAgg.windowStart()).isEqualTo(Instant.parse("2026-12-14T02:02:00Z"));
        assertThat(secondAgg.salesCount()).isEqualTo(2L);
        assertThat(secondAgg.totalUnits()).isEqualTo(3L);
        assertThat(secondAgg.totalAmount()).isEqualTo(40000L);

        SaleAggregatedEvent nextWindowAgg = aggregates.get(2);
        assertThat(nextWindowAgg.windowStart()).isEqualTo(Instant.parse("2026-12-14T02:03:00Z"));
        assertThat(nextWindowAgg.salesCount()).isEqualTo(1L);
        assertThat(nextWindowAgg.totalAmount()).isEqualTo(50000L);
    }

    @Test
    void rejectsSaleExceedingBusinessLimitsWithoutPublishingProcessedOrAggregate() {
        SaleValidatedEvent excessiveQty = new SaleValidatedEvent(
                "evt-rej-1",
                "sale-rej-1",
                "corr-rej-1",
                "store-vap-01",
                Instant.parse("2026-12-14T02:02:10Z"),
                Instant.parse("2026-12-14T02:02:11Z"),
                List.of(new SaleValidatedItemEvent("p-001", "Teclado", 50, 45990))
        );

        validatedTopic.pipeInput("sale-rej-1", objectMapper.writeValueAsString(excessiveQty));

        assertThat(processedTopic.isEmpty()).isTrue();
        assertThat(aggregatedTopic.isEmpty()).isTrue();

        KeyValue<String, String> rejectedRecord = rejectedTopic.readKeyValue();
        assertThat(rejectedRecord.key).isEqualTo("sale-rej-1");
        SaleRejectedEvent rejected = objectMapper.readValue(rejectedRecord.value, SaleRejectedEvent.class);
        assertThat(rejected.saleId()).isEqualTo("sale-rej-1");
        assertThat(rejected.stage()).isEqualTo("BUSINESS");
        assertThat(rejected.reason()).contains("exceeds maximum allowed");

        KeyValueStore<String, String> dedupStore = testDriver.getKeyValueStore(SaleBusinessTopology.DEDUP_STORE_NAME);
        IdempotencyRecord stored = objectMapper.readValue(dedupStore.get("evt-rej-1"), IdempotencyRecord.class);
        assertThat(stored.outcomeType()).isEqualTo("REJECTED");
    }

    @Test
    void lateSaleWithinGraceIsAggregatedNormally() {
        // Stream time advances to 02:02:10; a sale from window [02:01, 02:02) still fits (end + 15s = 02:02:15).
        validatedTopic.pipeInput("sale-g1", saleJson("evt-g1", "sale-g1", "store-scl-01", "2026-12-14T02:02:10Z"));
        validatedTopic.pipeInput("sale-g2", saleJson("evt-g2", "sale-g2", "store-scl-01", "2026-12-14T02:01:55Z"));

        assertThat(processedTopic.readValuesToList()).hasSize(2);
        assertThat(dlqTopic.isEmpty()).isTrue();
        List<SaleAggregatedEvent> aggregates = readAggregates();
        assertThat(aggregates).anySatisfy(agg ->
                assertThat(agg.windowStart()).isEqualTo(Instant.parse("2026-12-14T02:01:00Z")));
    }

    @Test
    void lateSaleBeyondGraceIsProcessedButRoutedToDlqInsteadOfAggregate() {
        // Stream time advances to 02:03:30; window [02:01, 02:02) closed at 02:02:15.
        validatedTopic.pipeInput("sale-l1", saleJson("evt-l1", "sale-l1", "store-scl-01", "2026-12-14T02:03:30Z"));
        validatedTopic.pipeInput("sale-l2", saleJson("evt-l2", "sale-l2", "store-scl-01", "2026-12-14T02:01:10Z"));

        // The late sale is still a valid, PROCESSED sale (not confused with an invalid message).
        List<String> processed = processedTopic.readValuesToList();
        assertThat(processed).hasSize(2);
        assertThat(processed).anySatisfy(json -> assertThat(json).contains("sale-l2"));
        assertThat(rejectedTopic.isEmpty()).isTrue();

        // ...but it is excluded from the window aggregate and reported in the DLQ with its reason.
        List<SaleAggregatedEvent> aggregates = readAggregates();
        assertThat(aggregates).hasSize(1);
        assertThat(aggregates.get(0).windowStart()).isEqualTo(Instant.parse("2026-12-14T02:03:00Z"));

        KeyValue<String, String> dlqRecord = dlqTopic.readKeyValue();
        assertThat(dlqRecord.key).isEqualTo("store-scl-01");
        SaleRawDlqEvent dlq = objectMapper.readValue(dlqRecord.value, SaleRawDlqEvent.class);
        assertThat(dlq.eventId()).isEqualTo("evt-l2");
        assertThat(dlq.saleId()).isEqualTo("sale-l2");
        assertThat(dlq.sourceTopic()).isEqualTo("ventas-procesadas");
        assertThat(dlq.rawPayload()).contains("sale-l2");
        assertThat(dlq.errors()).singleElement().asString()
                .startsWith(LateEventObserverProcessor.LATE_REASON)
                .contains("grace=PT15S");
        assertThat(dlqTopic.isEmpty()).isTrue();

        assertThat(meterRegistry.get(LateEventObserverProcessor.LATE_COUNTER).tag("storeId", "store-scl-01")
                .counter().count()).isEqualTo(1.0);
    }

    private String saleJson(String eventId, String saleId, String storeId, String eventTime) {
        return objectMapper.writeValueAsString(new SaleValidatedEvent(
                eventId,
                saleId,
                "corr-" + saleId,
                storeId,
                Instant.parse(eventTime),
                Instant.parse(eventTime).plusSeconds(1),
                List.of(new SaleValidatedItemEvent("p-001", "Teclado", 1, 45990))
        ));
    }

    private List<SaleAggregatedEvent> readAggregates() {
        return aggregatedTopic.readValuesToList().stream()
                .map(json -> objectMapper.readValue(json, SaleAggregatedEvent.class))
                .toList();
    }
}
