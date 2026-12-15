package com.ET.SaleProcessor.streams;

import com.ET.SaleProcessor.event.SaleValidatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@RequiredArgsConstructor
public class SaleEventTimeExtractor implements TimestampExtractor {

    private final ObjectMapper objectMapper;

    @Override
    public long extract(ConsumerRecord<Object, Object> record, long partitionTime) {
        if (record.value() instanceof String payload && !payload.isBlank()) {
            try {
                SaleValidatedEvent event = objectMapper.readValue(payload, SaleValidatedEvent.class);
                if (event != null && event.eventTime() != null) {
                    return event.eventTime().toEpochMilli();
                }
            } catch (JacksonException ex) {
                log.warn("Could not extract eventTime from payload on topic={} offset={}", record.topic(), record.offset());
            }
        }
        if (record.timestamp() >= 0) {
            return record.timestamp();
        }
        return partitionTime >= 0 ? partitionTime : System.currentTimeMillis();
    }
}
