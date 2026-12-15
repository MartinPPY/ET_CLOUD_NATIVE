package com.ET.SaleProcessor.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record StoreWindowAccumulator(
        long salesCount,
        long totalUnits,
        long totalAmount,
        Instant lastEventTime
) {

    public static StoreWindowAccumulator empty() {
        return new StoreWindowAccumulator(0L, 0L, 0L, null);
    }

    public StoreWindowAccumulator add(long units, long amount, Instant eventTime) {
        Instant latest = lastEventTime;
        if (eventTime != null && (latest == null || eventTime.isAfter(latest))) {
            latest = eventTime;
        }
        return new StoreWindowAccumulator(
                salesCount + 1L,
                totalUnits + units,
                totalAmount + amount,
                latest
        );
    }
}
