package com.ET.SaleProcessor.streams;

import com.ET.SaleProcessor.event.SaleProcessedEvent;
import com.ET.SaleProcessor.event.SaleRawDlqEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Detects processed sales whose eventTime falls in a tumbling window that is already closed
 * (window end + grace <= stream time). Kafka Streams would drop them silently in the windowed
 * aggregation; this processor logs them, counts them and routes them to ventas-raw-dlq with the
 * reason LATE_EVENT_BEYOND_GRACE. The sale itself is still PROCESSED (ventas-procesadas was already
 * emitted upstream): it only stays out of the per-store window aggregate.
 *
 * <p>Runs in the same sub-topology as the aggregation (after the explicit repartition by storeId),
 * so both see the same stream time.
 */
@Slf4j
public class LateEventObserverProcessor implements FixedKeyProcessor<String, String, WindowedSale> {

    public static final String LATE_REASON = "LATE_EVENT_BEYOND_GRACE";
    public static final String EVENT_TYPE_LATE = "SALE_LATE_BEYOND_GRACE";
    public static final String LATE_COUNTER = "sales.late.events.dropped";

    private static final String HEADER_EVENT_TYPE = "X-Event-Type";

    private final long windowSizeMs;
    private final long graceMs;
    private final Duration grace;
    private final String sourceTopic;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    private FixedKeyProcessorContext<String, WindowedSale> context;

    public LateEventObserverProcessor(
            Duration windowSize,
            Duration grace,
            String sourceTopic,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            Clock clock
    ) {
        this.windowSizeMs = windowSize.toMillis();
        this.graceMs = grace.toMillis();
        this.grace = grace;
        this.sourceTopic = sourceTopic;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, WindowedSale> context) {
        this.context = context;
    }

    @Override
    public void process(FixedKeyRecord<String, String> record) {
        long eventTimeMs = record.timestamp();
        long streamTimeMs = context.currentStreamTimeMs();

        if (!isBeyondGrace(eventTimeMs, streamTimeMs)) {
            context.forward(record.withValue(WindowedSale.onTime(record.value())));
            return;
        }

        SaleProcessedEvent sale = parse(record.value());
        String storeId = record.key() != null ? record.key() : "unknown-store";
        String reason = LATE_REASON
                + ": eventTime=" + Instant.ofEpochMilli(eventTimeMs)
                + ", streamTime=" + Instant.ofEpochMilli(streamTimeMs)
                + ", windowEnd=" + Instant.ofEpochMilli(windowStart(eventTimeMs) + windowSizeMs)
                + ", grace=" + grace;

        log.warn("Late sale beyond grace excluded from window aggregate: eventId={} saleId={} storeId={} {} -> DLQ",
                sale != null ? sale.eventId() : null,
                sale != null ? sale.saleId() : null,
                storeId,
                reason);
        Counter.builder(LATE_COUNTER)
                .description("Processed sales that arrived after the window grace period (excluded from ventas-agregadas)")
                .tag("storeId", storeId)
                .register(meterRegistry)
                .increment();

        SaleRawDlqEvent dlqEvent = new SaleRawDlqEvent(
                sale != null ? sale.eventId() : null,
                sale != null ? sale.saleId() : null,
                sale != null ? sale.correlationId() : null,
                sourceTopic,
                record.value(),
                List.of(reason),
                Instant.now(clock)
        );
        context.forward(record
                .withValue(WindowedSale.late(objectMapper.writeValueAsString(dlqEvent)))
                .withHeaders(withEventType(record.headers())));
    }

    /** Same rule as the windowed aggregation: the record is dropped once its window end + grace <= stream time. */
    boolean isBeyondGrace(long eventTimeMs, long streamTimeMs) {
        if (eventTimeMs < 0 || streamTimeMs < 0) {
            return false;
        }
        return windowStart(eventTimeMs) + windowSizeMs + graceMs <= streamTimeMs;
    }

    private long windowStart(long eventTimeMs) {
        return eventTimeMs - (eventTimeMs % windowSizeMs);
    }

    private Headers withEventType(Headers source) {
        RecordHeaders headers = new RecordHeaders();
        if (source != null) {
            source.forEach(header -> {
                if (!HEADER_EVENT_TYPE.equals(header.key())) {
                    headers.add(header.key(), header.value());
                }
            });
        }
        headers.add(HEADER_EVENT_TYPE, EVENT_TYPE_LATE.getBytes(StandardCharsets.UTF_8));
        return headers;
    }

    private SaleProcessedEvent parse(String payload) {
        try {
            return objectMapper.readValue(payload, SaleProcessedEvent.class);
        } catch (JacksonException ex) {
            log.warn("Could not parse late processed sale payload", ex);
            return null;
        }
    }
}
