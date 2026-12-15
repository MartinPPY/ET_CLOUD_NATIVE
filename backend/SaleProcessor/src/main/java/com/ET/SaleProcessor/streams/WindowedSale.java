package com.ET.SaleProcessor.streams;

/**
 * Processed sale tagged by {@link LateEventObserverProcessor}: on-time sales carry the processed payload
 * and continue to the window aggregation; late ones carry the DLQ envelope.
 */
public record WindowedSale(boolean late, String payload) {

    public static WindowedSale onTime(String processedPayload) {
        return new WindowedSale(false, processedPayload);
    }

    public static WindowedSale late(String dlqPayload) {
        return new WindowedSale(true, dlqPayload);
    }
}
