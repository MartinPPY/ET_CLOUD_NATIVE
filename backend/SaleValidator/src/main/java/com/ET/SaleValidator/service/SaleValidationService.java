package com.ET.SaleValidator.service;

import com.ET.SaleValidator.config.AppValidatorProperties;
import com.ET.SaleValidator.event.SaleRawDlqEvent;
import com.ET.SaleValidator.event.SaleRawEvent;
import com.ET.SaleValidator.event.SaleRawItemEvent;
import com.ET.SaleValidator.event.SaleRejectedEvent;
import com.ET.SaleValidator.event.SaleValidatedEvent;
import com.ET.SaleValidator.event.SaleValidatedItemEvent;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class SaleValidationService {

    public static final String STAGE_VALIDATION = "VALIDATION";

    private final ObjectMapper objectMapper;
    private final AppValidatorProperties properties;
    private final Clock clock;

    public ValidationOutcome validate(
            String recordKey,
            String rawPayload,
            String headerCorrelationId,
            String headerEventId,
            String sourceTopic
    ) {
        Instant now = Instant.now(clock);
        String fallbackSaleId = normalizeBlankToNull(recordKey);
        String fallbackCorrelationId = normalizeBlankToNull(headerCorrelationId);
        String fallbackEventId = normalizeBlankToNull(headerEventId);

        if (!hasText(rawPayload)) {
            return buildRejection(
                    fallbackEventId,
                    fallbackSaleId,
                    fallbackCorrelationId,
                    sourceTopic,
                    rawPayload,
                    List.of("Raw payload is empty"),
                    now
            );
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawPayload);
        } catch (JacksonException ex) {
            return buildRejection(
                    fallbackEventId,
                    fallbackSaleId,
                    fallbackCorrelationId,
                    sourceTopic,
                    rawPayload,
                    List.of("Malformed JSON payload: " + safeMessage(ex)),
                    now
            );
        }

        if (root == null || !root.isObject()) {
            return buildRejection(
                    fallbackEventId,
                    fallbackSaleId,
                    fallbackCorrelationId,
                    sourceTopic,
                    rawPayload,
                    List.of("Payload must be a JSON object"),
                    now
            );
        }

        String bestEventId = firstNonBlank(extractText(root, "eventId"), fallbackEventId);
        String bestSaleId = firstNonBlank(extractText(root, "saleId"), fallbackSaleId);
        String bestCorrelationId = firstNonBlank(extractText(root, "correlationId"), fallbackCorrelationId);

        SaleRawEvent parsed;
        try {
            parsed = objectMapper.treeToValue(root, SaleRawEvent.class);
        } catch (JacksonException ex) {
            return buildRejection(
                    bestEventId,
                    bestSaleId,
                    bestCorrelationId,
                    sourceTopic,
                    rawPayload,
                    List.of("Invalid schema or field types: " + safeMessage(ex)),
                    now
            );
        }

        List<String> errors = new ArrayList<>();

        String eventId = firstNonBlank(normalizeBlankToNull(parsed.eventId()), fallbackEventId);
        if (eventId == null) {
            errors.add("Missing required field: eventId");
        }

        String saleId = normalizeBlankToNull(parsed.saleId());
        if (saleId == null) {
            errors.add("Missing required field: saleId");
        }

        String storeId = normalizeBlankToNull(parsed.storeId());
        if (storeId == null) {
            errors.add("Missing required field: storeId");
        }

        Instant eventTime = parsed.eventTime();
        if (eventTime == null) {
            errors.add("Missing required field: eventTime");
        } else {
            Instant earliestAllowed = now.minus(properties.getMaxPastAge());
            Instant latestAllowed = now.plus(properties.getMaxFutureSkew());
            if (eventTime.isBefore(earliestAllowed)) {
                errors.add("eventTime is older than allowed maxPastAge (" + properties.getMaxPastAge() + ")");
            } else if (eventTime.isAfter(latestAllowed)) {
                errors.add("eventTime exceeds allowed maxFutureSkew (" + properties.getMaxFutureSkew() + ")");
            }
        }

        List<SaleValidatedItemEvent> normalizedItems = new ArrayList<>();
        if (parsed.items() == null || parsed.items().isEmpty()) {
            errors.add("Sale must contain at least one item");
        } else {
            for (int index = 0; index < parsed.items().size(); index++) {
                SaleRawItemEvent item = parsed.items().get(index);
                if (item == null) {
                    errors.add("Item at index " + index + " is null");
                    continue;
                }
                String productId = normalizeBlankToNull(item.productId());
                if (productId == null) {
                    errors.add("Item at index " + index + " is missing productId");
                }
                if (item.quantity() == null || item.quantity() <= 0) {
                    errors.add("Invalid quantity for product " + (productId != null ? productId : ("#" + index)));
                }
                if (item.unitPrice() == null || item.unitPrice() <= 0) {
                    errors.add("Invalid unit price for product " + (productId != null ? productId : ("#" + index)));
                }

                if (productId != null && item.quantity() != null && item.quantity() > 0
                        && item.unitPrice() != null && item.unitPrice() > 0) {
                    String normalizedName = firstNonBlank(normalizeBlankToNull(item.productName()), productId);
                    normalizedItems.add(new SaleValidatedItemEvent(
                            productId,
                            normalizedName,
                            item.quantity(),
                            item.unitPrice()
                    ));
                }
            }
        }

        String correlationId = firstNonBlank(
                normalizeBlankToNull(parsed.correlationId()),
                fallbackCorrelationId,
                bestSaleId
        );

        if (!errors.isEmpty()) {
            return buildRejection(
                    eventId != null ? eventId : bestEventId,
                    bestSaleId,
                    correlationId,
                    sourceTopic,
                    rawPayload,
                    errors,
                    now
            );
        }

        SaleValidatedEvent validatedEvent = new SaleValidatedEvent(
                eventId,
                saleId,
                correlationId,
                storeId,
                eventTime,
                now,
                normalizedItems
        );
        return ValidationOutcome.accepted(validatedEvent);
    }

    private ValidationOutcome buildRejection(
            String eventId,
            String saleId,
            String correlationId,
            String sourceTopic,
            String rawPayload,
            List<String> errors,
            Instant now
    ) {
        String resolvedCorrelationId = firstNonBlank(correlationId, saleId);
        SaleRawDlqEvent dlqEvent = new SaleRawDlqEvent(
                eventId,
                saleId,
                resolvedCorrelationId,
                sourceTopic,
                rawPayload,
                List.copyOf(errors),
                now
        );

        SaleRejectedEvent rejectedEvent = null;
        if (hasText(saleId)) {
            rejectedEvent = new SaleRejectedEvent(
                    eventId,
                    saleId,
                    resolvedCorrelationId,
                    String.join("; ", errors),
                    STAGE_VALIDATION,
                    now
            );
        }

        return ValidationOutcome.rejected(dlqEvent, rejectedEvent);
    }

    private String extractText(JsonNode root, String fieldName) {
        JsonNode node = root.get(fieldName);
        if (node == null || !node.isString()) {
            return null;
        }
        return normalizeBlankToNull(node.asString());
    }

    private String safeMessage(Exception ex) {
        String msg = ex.getMessage();
        if (msg == null || msg.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return msg.length() > 300 ? msg.substring(0, 300) : msg;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private String normalizeBlankToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
