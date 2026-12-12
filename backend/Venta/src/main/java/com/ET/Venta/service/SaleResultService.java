package com.ET.Venta.service;

import com.ET.Venta.entity.SaleEntity;
import com.ET.Venta.entity.SaleItemEntity;
import com.ET.Venta.entity.SaleStatus;
import com.ET.Venta.event.SaleProcessedEvent;
import com.ET.Venta.event.SaleProcessedItemEvent;
import com.ET.Venta.event.SaleRejectedEvent;
import com.ET.Venta.repository.SaleRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SaleResultService {

    private static final String DEFAULT_REJECTION_REASON = "Sale rejected by processing pipeline";

    private final SaleRepository saleRepository;

    @Transactional
    public void handleProcessedSale(SaleProcessedEvent event, String rawPayload) {
        if (event == null || !hasText(event.saleId())) {
            log.warn("Ignoring processed sale event without saleId");
            return;
        }

        Optional<SaleEntity> optionalSale = saleRepository.findById(event.saleId());
        if (optionalSale.isEmpty()) {
            log.warn("Received processed event for unknown saleId={}", event.saleId());
            return;
        }

        SaleEntity sale = optionalSale.get();
        if (sale.getStatus() == SaleStatus.PROCESSED) {
            log.debug("Sale {} is already PROCESSED; ignoring duplicate event", sale.getSaleId());
            return;
        }

        syncProcessedItems(sale, event);
        Integer computedTotal = resolveTotal(sale, event);
        Instant now = Instant.now();
        Instant processedAt = event.processedAt() != null ? event.processedAt() : now;

        sale.setTotal(computedTotal);
        sale.setProcessedAt(processedAt);
        if (hasText(event.correlationId())) {
            sale.setCorrelationId(event.correlationId().trim());
        }
        sale.setResultPayload(rawPayload);
        sale.setRejectionReason(null);
        sale.setUpdatedAt(now);

        // Persist final processing result before transitioning status to PROCESSED
        saleRepository.saveAndFlush(sale);

        sale.setStatus(SaleStatus.PROCESSED);
        sale.setUpdatedAt(Instant.now());
        saleRepository.saveAndFlush(sale);

        log.info("Marked sale {} as PROCESSED (total={}, correlationId={})",
                sale.getSaleId(), sale.getTotal(), sale.getCorrelationId());
    }

    @Transactional
    public void handleRejectedSale(SaleRejectedEvent event, String rawPayload) {
        if (event == null || !hasText(event.saleId())) {
            log.warn("Ignoring rejected sale event without saleId");
            return;
        }

        Optional<SaleEntity> optionalSale = saleRepository.findById(event.saleId());
        if (optionalSale.isEmpty()) {
            log.warn("Received rejected event for unknown saleId={}", event.saleId());
            return;
        }

        SaleEntity sale = optionalSale.get();
        if (sale.getStatus() == SaleStatus.PROCESSED || sale.getStatus() == SaleStatus.REJECTED) {
            log.info("Sale {} is already {}; ignoring rejected event", sale.getSaleId(), sale.getStatus());
            return;
        }

        Instant now = Instant.now();
        Instant processedAt = event.processedAt() != null ? event.processedAt() : now;

        sale.setRejectionReason(hasText(event.reason()) ? event.reason().trim() : DEFAULT_REJECTION_REASON);
        sale.setProcessedAt(processedAt);
        if (hasText(event.correlationId())) {
            sale.setCorrelationId(event.correlationId().trim());
        }
        sale.setResultPayload(rawPayload);
        sale.setStatus(SaleStatus.REJECTED);
        sale.setUpdatedAt(now);
        saleRepository.save(sale);

        log.info("Marked sale {} as REJECTED (reason={}, correlationId={})",
                sale.getSaleId(), sale.getRejectionReason(), sale.getCorrelationId());
    }

    private void syncProcessedItems(SaleEntity sale, SaleProcessedEvent event) {
        if (event.items() == null || event.items().isEmpty()) {
            return;
        }
        Map<String, SaleProcessedItemEvent> eventItemsByProductId = event.items()
                .stream()
                .filter(item -> hasText(item.productId()))
                .collect(Collectors.toMap(SaleProcessedItemEvent::productId, Function.identity(), (first, second) -> second));

        for (SaleItemEntity existing : sale.getItems()) {
            SaleProcessedItemEvent incoming = eventItemsByProductId.get(existing.getProductId());
            if (incoming != null) {
                if (incoming.unitPrice() != null) {
                    existing.setUnitPrice(incoming.unitPrice());
                }
                if (hasText(incoming.productName())) {
                    existing.setProductName(incoming.productName());
                }
            }
        }
    }

    private Integer resolveTotal(SaleEntity sale, SaleProcessedEvent event) {
        if (event.total() != null) {
            return event.total();
        }
        if (event.items() != null && !event.items().isEmpty()) {
            return event.items().stream()
                    .mapToInt(item -> safeInt(item.quantity()) * safeInt(item.unitPrice()))
                    .sum();
        }
        return sale.getItems().stream()
                .mapToInt(item -> safeInt(item.getQuantity()) * safeInt(item.getUnitPrice()))
                .sum();
    }

    private int safeInt(Integer value) {
        return value != null ? value : 0;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
