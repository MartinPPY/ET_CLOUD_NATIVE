package com.ET.Administrador.client;

import com.ET.Administrador.dto.CreateSaleRequest;
import com.ET.Administrador.dto.CreateSaleResponse;
import com.ET.Administrador.dto.ProcessedSaleDto;
import com.ET.Administrador.dto.ProductDto;
import com.ET.Administrador.dto.SaleStatus;
import com.ET.Administrador.dto.SaleStatusResponse;
import com.ET.Administrador.dto.StoreDto;
import com.ET.Administrador.exception.DownstreamServiceException;
import com.ET.Administrador.security.SecurityConstants;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
public class SalesCrudClient {

    private static final ParameterizedTypeReference<List<StoreDto>> STORE_LIST_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<ProductDto>> PRODUCT_LIST_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<ProcessedSaleDto>> PROCESSED_SALE_LIST_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public SalesCrudClient(RestClient salesCrudRestClient, ObjectMapper objectMapper) {
        this.restClient = salesCrudRestClient;
        this.objectMapper = objectMapper;
    }

    public List<StoreDto> getStores(String correlationId) {
        return execute(() -> {
            List<StoreDto> stores = restClient.get()
                    .uri("/stores")
                    .header(SecurityConstants.HEADER_CORRELATION_ID, correlationId)
                    .retrieve()
                    .body(STORE_LIST_TYPE);
            return stores != null ? stores : List.of();
        });
    }

    public List<ProductDto> getProducts(String correlationId) {
        return execute(() -> {
            List<ProductDto> products = restClient.get()
                    .uri("/products")
                    .header(SecurityConstants.HEADER_CORRELATION_ID, correlationId)
                    .retrieve()
                    .body(PRODUCT_LIST_TYPE);
            return products != null ? products : List.of();
        });
    }

    public CreateSaleResponse createSale(
            CreateSaleRequest request,
            String idempotencyKey,
            String correlationId,
            String userId
    ) {
        return execute(() -> restClient.post()
                .uri("/sales")
                .contentType(MediaType.APPLICATION_JSON)
                .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, idempotencyKey)
                .header(SecurityConstants.HEADER_CORRELATION_ID, correlationId)
                .header(SecurityConstants.HEADER_USER_ID, userId)
                .body(request)
                .retrieve()
                .body(CreateSaleResponse.class));
    }

    public SaleStatusResponse getSaleStatus(String saleId, String correlationId) {
        return execute(() -> restClient.get()
                .uri("/sales/{saleId}/status", saleId)
                .header(SecurityConstants.HEADER_CORRELATION_ID, correlationId)
                .retrieve()
                .body(SaleStatusResponse.class));
    }

    public List<ProcessedSaleDto> getProcessedSales(String correlationId) {
        return execute(() -> {
            List<ProcessedSaleDto> sales = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/sales")
                            .queryParam("status", SaleStatus.PROCESSED.name())
                            .build())
                    .header(SecurityConstants.HEADER_CORRELATION_ID, correlationId)
                    .retrieve()
                    .body(PROCESSED_SALE_LIST_TYPE);
            return sales != null ? sales : List.of();
        });
    }

    private <T> T execute(Supplier<T> call) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            int rawStatus = ex.getStatusCode().value();
            HttpStatus mappedStatus = mapHttpStatus(rawStatus);
            String message = mappedStatus.is5xxServerError()
                    ? "Downstream sales service returned an error"
                    : extractErrorMessage(ex, mappedStatus.getReasonPhrase());
            throw new DownstreamServiceException(mappedStatus, message, ex);
        } catch (ResourceAccessException ex) {
            throw new DownstreamServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Downstream sales service is currently unavailable",
                    ex
            );
        }
    }

    private HttpStatus mapHttpStatus(int statusCode) {
        if (statusCode == HttpStatus.BAD_REQUEST.value()) {
            return HttpStatus.BAD_REQUEST;
        }
        if (statusCode == HttpStatus.NOT_FOUND.value()) {
            return HttpStatus.NOT_FOUND;
        }
        if (statusCode == HttpStatus.CONFLICT.value()) {
            return HttpStatus.CONFLICT;
        }
        if (statusCode >= 400 && statusCode < 500) {
            HttpStatus resolved = HttpStatus.resolve(statusCode);
            return resolved != null ? resolved : HttpStatus.BAD_REQUEST;
        }
        return HttpStatus.BAD_GATEWAY;
    }

    private String extractErrorMessage(RestClientResponseException ex, String fallback) {
        String responseBody = ex.getResponseBodyAsString();
        if (responseBody == null || responseBody.isBlank()) {
            return fallback;
        }
        try {
            Map<?, ?> bodyMap = objectMapper.readValue(responseBody, Map.class);
            Object message = bodyMap.get("message");
            if (message instanceof String msg && !msg.isBlank()) {
                return msg;
            }
            Object detail = bodyMap.get("detail");
            if (detail instanceof String msg && !msg.isBlank()) {
                return msg;
            }
        } catch (JacksonException parseEx) {
            log.debug("Could not parse downstream error body as JSON: {}", parseEx.getMessage());
        }
        return fallback;
    }
}
