package com.ET.SaleProcessor.service;

import com.ET.SaleProcessor.config.AppProcessorProperties;
import com.ET.SaleProcessor.event.SaleOutcomeEnvelope;
import com.ET.SaleProcessor.event.SaleProcessedEvent;
import com.ET.SaleProcessor.event.SaleProcessedItemEvent;
import com.ET.SaleProcessor.event.SaleRejectedEvent;
import com.ET.SaleProcessor.event.SaleValidatedEvent;
import com.ET.SaleProcessor.event.SaleValidatedItemEvent;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SaleBusinessRulesService {

    public static final String STAGE_BUSINESS = "BUSINESS";

    private final AppProcessorProperties properties;
    private final Clock clock;

    public SaleOutcomeEnvelope process(SaleValidatedEvent event) {
        Instant now = Instant.now(clock);
        if (event == null || !hasText(event.saleId()) || !hasText(event.storeId())
                || event.items() == null || event.items().isEmpty()) {
            return reject(event, "Validated sale is missing required business fields", now);
        }

        List<SaleProcessedItemEvent> processedItems = new ArrayList<>();
        int runningTotal = 0;

        for (SaleValidatedItemEvent item : event.items()) {
            if (item == null || !hasText(item.productId())) {
                return reject(event, "Sale contains an invalid item entry", now);
            }
            if (item.quantity() == null || item.quantity() <= 0) {
                return reject(event, "Invalid quantity for product " + item.productId(), now);
            }
            if (item.quantity() > properties.getMaxItemQuantity()) {
                return reject(
                        event,
                        "Quantity " + item.quantity() + " for product " + item.productId()
                                + " exceeds maximum allowed (" + properties.getMaxItemQuantity() + ")",
                        now
                );
            }
            if (item.unitPrice() == null || item.unitPrice() <= 0) {
                return reject(event, "Invalid unit price for product " + item.productId(), now);
            }

            int lineTotal;
            try {
                lineTotal = Math.multiplyExact(item.quantity(), item.unitPrice());
                runningTotal = Math.addExact(runningTotal, lineTotal);
            } catch (ArithmeticException ex) {
                return reject(event, "Sale total overflow for product " + item.productId(), now);
            }

            processedItems.add(new SaleProcessedItemEvent(
                    item.productId(),
                    hasText(item.productName()) ? item.productName() : item.productId(),
                    item.quantity(),
                    item.unitPrice(),
                    lineTotal
            ));
        }

        if (runningTotal <= 0) {
            return reject(event, "Computed sale total must be greater than 0", now);
        }

        if (runningTotal > properties.getMaxSaleTotal()) {
            return reject(
                    event,
                    "Computed sale total " + runningTotal + " exceeds maximum allowed (" + properties.getMaxSaleTotal() + ")",
                    now
            );
        }

        SaleProcessedEvent processedEvent = new SaleProcessedEvent(
                event.eventId(),
                event.saleId(),
                event.correlationId(),
                event.storeId(),
                processedItems,
                runningTotal,
                event.eventTime() != null ? event.eventTime() : now,
                now
        );
        return SaleOutcomeEnvelope.processed(processedEvent);
    }

    private SaleOutcomeEnvelope reject(SaleValidatedEvent event, String reason, Instant now) {
        String eventId = event != null ? event.eventId() : null;
        String saleId = event != null ? event.saleId() : null;
        String correlationId = event != null ? event.correlationId() : null;
        return SaleOutcomeEnvelope.rejected(new SaleRejectedEvent(
                eventId,
                saleId,
                correlationId,
                reason,
                STAGE_BUSINESS,
                now
        ));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
