package com.ET.Venta.service;

import com.ET.Venta.config.AppKafkaProperties;
import com.ET.Venta.dto.CreateSaleItemRequest;
import com.ET.Venta.dto.CreateSaleRequest;
import com.ET.Venta.dto.CreateSaleResponse;
import com.ET.Venta.dto.ProcessedSaleResponse;
import com.ET.Venta.dto.SaleItemDto;
import com.ET.Venta.dto.SaleStatusResponse;
import com.ET.Venta.entity.OutboxEventEntity;
import com.ET.Venta.entity.OutboxStatus;
import com.ET.Venta.entity.ProductEntity;
import com.ET.Venta.entity.SaleEntity;
import com.ET.Venta.entity.SaleItemEntity;
import com.ET.Venta.entity.SaleStatus;
import com.ET.Venta.event.SaleRawEvent;
import com.ET.Venta.event.SaleRawItemEvent;
import com.ET.Venta.exception.ResourceNotFoundException;
import com.ET.Venta.repository.OutboxEventRepository;
import com.ET.Venta.repository.ProductRepository;
import com.ET.Venta.repository.SaleRepository;
import com.ET.Venta.repository.StoreRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class SaleService {

    private static final String AGGREGATE_TYPE_SALE = "SALE";
    private static final String EVENT_TYPE_SALE_CREATED = "SALE_CREATED";

    private final SaleRepository saleRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final StoreRepository storeRepository;
    private final ProductRepository productRepository;
    private final AppKafkaProperties kafkaProperties;
    private final ObjectMapper objectMapper;

    @Transactional
    public CreateSaleResponse createSale(
            CreateSaleRequest request,
            String idempotencyKey,
            String correlationId,
            String createdBy
    ) {
        String normalizedIdempotencyKey = normalizeBlankToNull(idempotencyKey);
        if (normalizedIdempotencyKey != null) {
            Optional<SaleEntity> existing = saleRepository.findByIdempotencyKey(normalizedIdempotencyKey);
            if (existing.isPresent()) {
                SaleEntity sale = existing.get();
                return new CreateSaleResponse(sale.getSaleId(), sale.getStatus(), sale.getCreatedAt());
            }
        }

        if (!storeRepository.existsById(request.storeId())) {
            throw new ResourceNotFoundException("Store not found: " + request.storeId());
        }

        if (request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException("Sale must contain at least one item");
        }

        Instant now = Instant.now();
        Instant resolvedEventTime = request.eventTime() != null ? request.eventTime() : now;
        String saleId = UUID.randomUUID().toString();
        String resolvedCorrelationId = hasText(correlationId) ? correlationId.trim() : UUID.randomUUID().toString();

        SaleEntity sale = SaleEntity.builder()
                .saleId(saleId)
                .storeId(request.storeId())
                .status(SaleStatus.PENDING)
                .idempotencyKey(normalizedIdempotencyKey)
                .correlationId(resolvedCorrelationId)
                .createdBy(normalizeBlankToNull(createdBy))
                .total(null)
                .rejectionReason(null)
                .resultPayload(null)
                .eventTime(resolvedEventTime)
                .createdAt(now)
                .processedAt(null)
                .updatedAt(now)
                .build();

        List<SaleRawItemEvent> rawItems = new ArrayList<>();
        for (CreateSaleItemRequest itemRequest : request.items()) {
            if (itemRequest.quantity() == null || itemRequest.quantity() <= 0) {
                throw new IllegalArgumentException("Quantity must be greater than 0 for product: " + itemRequest.productId());
            }
            ProductEntity product = productRepository.findById(itemRequest.productId())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + itemRequest.productId()));

            sale.addItem(SaleItemEntity.builder()
                    .productId(product.getId())
                    .productName(product.getName())
                    .quantity(itemRequest.quantity())
                    .unitPrice(product.getPrice())
                    .build());

            rawItems.add(new SaleRawItemEvent(
                    product.getId(),
                    product.getName(),
                    itemRequest.quantity(),
                    product.getPrice()
            ));
        }

        saleRepository.save(sale);

        String eventId = UUID.randomUUID().toString();
        SaleRawEvent rawEvent = new SaleRawEvent(
                eventId,
                saleId,
                resolvedCorrelationId,
                sale.getStoreId(),
                resolvedEventTime,
                rawItems
        );
        String payload = objectMapper.writeValueAsString(rawEvent);

        OutboxEventEntity outboxEvent = OutboxEventEntity.builder()
                .id(eventId)
                .aggregateType(AGGREGATE_TYPE_SALE)
                .aggregateId(saleId)
                .eventType(EVENT_TYPE_SALE_CREATED)
                .topic(kafkaProperties.getTopics().getSalesRaw())
                .correlationId(resolvedCorrelationId)
                .payload(payload)
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createdAt(now)
                .build();

        outboxEventRepository.save(outboxEvent);

        return new CreateSaleResponse(sale.getSaleId(), sale.getStatus(), sale.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public SaleStatusResponse getSaleStatus(String saleId) {
        SaleEntity sale = saleRepository.findById(saleId)
                .orElseThrow(() -> new ResourceNotFoundException("Sale not found: " + saleId));
        return new SaleStatusResponse(sale.getSaleId(), sale.getStatus(), sale.getRejectionReason());
    }

    @Transactional(readOnly = true)
    public List<ProcessedSaleResponse> listProcessedSales(SaleStatus requestedStatus) {
        if (requestedStatus != null && requestedStatus != SaleStatus.PROCESSED) {
            throw new IllegalArgumentException("Only status=PROCESSED is allowed when querying processed sales");
        }
        return saleRepository.findByStatusOrderByProcessedAtDesc(SaleStatus.PROCESSED)
                .stream()
                .map(this::toProcessedSaleResponse)
                .toList();
    }

    private ProcessedSaleResponse toProcessedSaleResponse(SaleEntity sale) {
        List<SaleItemDto> items = sale.getItems()
                .stream()
                .map(item -> new SaleItemDto(
                        item.getProductId(),
                        item.getProductName(),
                        item.getQuantity(),
                        item.getUnitPrice()
                ))
                .toList();

        return new ProcessedSaleResponse(
                sale.getSaleId(),
                sale.getStoreId(),
                sale.getStatus(),
                items,
                sale.getTotal(),
                sale.getEventTime() != null ? sale.getEventTime() : sale.getCreatedAt(),
                sale.getProcessedAt()
        );
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String normalizeBlankToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }
}
