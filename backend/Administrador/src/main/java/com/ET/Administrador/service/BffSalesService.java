package com.ET.Administrador.service;

import com.ET.Administrador.client.SalesCrudClient;
import com.ET.Administrador.dto.CreateSaleRequest;
import com.ET.Administrador.dto.CreateSaleResponse;
import com.ET.Administrador.dto.ProcessedSaleDto;
import com.ET.Administrador.dto.ProductDto;
import com.ET.Administrador.dto.SaleStatus;
import com.ET.Administrador.dto.SaleStatusResponse;
import com.ET.Administrador.dto.StoreDto;
import com.ET.Administrador.exception.InvalidSaleStatusFilterException;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
public class BffSalesService {

    private static final String FALLBACK_USER_ID = "unknown";

    private final SalesCrudClient salesCrudClient;

    public BffSalesService(SalesCrudClient salesCrudClient) {
        this.salesCrudClient = salesCrudClient;
    }

    public List<StoreDto> getStores(String correlationId) {
        return salesCrudClient.getStores(resolveOrGenerateUuid(correlationId));
    }

    public List<ProductDto> getProducts(String correlationId) {
        return salesCrudClient.getProducts(resolveOrGenerateUuid(correlationId));
    }

    public CreateSaleResponse createSale(
            CreateSaleRequest request,
            String idempotencyKey,
            String correlationId,
            Authentication authentication
    ) {
        String effectiveIdempotencyKey = resolveOrGenerateUuid(idempotencyKey);
        String effectiveCorrelationId = resolveOrGenerateUuid(correlationId);
        String userId = extractUserId(authentication);

        return salesCrudClient.createSale(
                request,
                effectiveIdempotencyKey,
                effectiveCorrelationId,
                userId
        );
    }

    public SaleStatusResponse getSaleStatus(String saleId, String correlationId) {
        return salesCrudClient.getSaleStatus(saleId, resolveOrGenerateUuid(correlationId));
    }

    public List<ProcessedSaleDto> getProcessedSales(String statusFilter, String correlationId) {
        if (statusFilter != null && !statusFilter.isBlank()
                && !SaleStatus.PROCESSED.name().equals(statusFilter.trim())) {
            throw new InvalidSaleStatusFilterException(
                    "Invalid status filter '" + statusFilter.trim() + "': only status=PROCESSED is allowed"
            );
        }

        List<ProcessedSaleDto> sales = salesCrudClient.getProcessedSales(resolveOrGenerateUuid(correlationId));
        if (sales == null) {
            return List.of();
        }
        return sales.stream()
                .filter(sale -> sale != null && sale.status() == SaleStatus.PROCESSED)
                .toList();
    }

    private String resolveOrGenerateUuid(String candidate) {
        return (candidate == null || candidate.isBlank())
                ? UUID.randomUUID().toString()
                : candidate.trim();
    }

    private String extractUserId(Authentication authentication) {
        if (authentication == null || authentication.getName() == null || authentication.getName().isBlank()) {
            return FALLBACK_USER_ID;
        }
        return authentication.getName();
    }
}
