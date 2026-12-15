package com.ET.Administrador;

import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ET.Administrador.client.SalesCrudClient;
import com.ET.Administrador.dto.CreateSaleRequest;
import com.ET.Administrador.dto.CreateSaleResponse;
import com.ET.Administrador.dto.ProcessedSaleDto;
import com.ET.Administrador.dto.ProductDto;
import com.ET.Administrador.dto.SaleItemDetailDto;
import com.ET.Administrador.dto.SaleStatus;
import com.ET.Administrador.dto.SaleStatusResponse;
import com.ET.Administrador.dto.StoreDto;
import com.ET.Administrador.exception.DownstreamServiceException;
import com.ET.Administrador.security.CorrelationIdResponseFilter;
import com.ET.Administrador.security.SecurityConstants;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class BffEndpointsSecurityAndContractTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CorrelationIdResponseFilter correlationIdResponseFilter;

    @MockitoBean
    private SalesCrudClient salesCrudClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(correlationIdResponseFilter)
                .apply(springSecurity())
                .build();
    }

    @Test
    void getStoresWithoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/stores"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"));

        verifyNoInteractions(salesCrudClient);
    }

    @Test
    void healthIsAvailableWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void prometheusEndpointIsNotBlockedBySecurity() throws Exception {
        int statusCode = mockMvc.perform(get("/actuator/prometheus")).andReturn().getResponse().getStatus();

        org.junit.jupiter.api.Assertions.assertNotEquals(HttpStatus.UNAUTHORIZED.value(), statusCode);
        org.junit.jupiter.api.Assertions.assertNotEquals(HttpStatus.FORBIDDEN.value(), statusCode);
    }

    @Test
    void getStoresAndProductsWithSalesReadScopeReturnExpectedContract() throws Exception {
        when(salesCrudClient.getStores(anyString())).thenReturn(List.of(
                new StoreDto("store-scl-01", "Santiago Centro")
        ));
        when(salesCrudClient.getProducts(anyString())).thenReturn(List.of(
                new ProductDto(
                        "p-001",
                        "KB-MEC-01",
                        "Mechanical Keyboard",
                        "Compact tactile keyboard",
                        BigDecimal.valueOf(45990),
                        12,
                        null
                )
        ));

        mockMvc.perform(get("/stores")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value("store-scl-01"))
                .andExpect(jsonPath("$[0].name").value("Santiago Centro"));

        mockMvc.perform(get("/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value("p-001"))
                .andExpect(jsonPath("$[0].sku").value("KB-MEC-01"))
                .andExpect(jsonPath("$[0].name").value("Mechanical Keyboard"))
                .andExpect(jsonPath("$[0].description").value("Compact tactile keyboard"))
                .andExpect(jsonPath("$[0].price").value(45990))
                .andExpect(jsonPath("$[0].stock").value(12))
                .andExpect(jsonPath("$[0].imageUrl").value(nullValue()));
    }

    @Test
    void postSalesWithOnlySalesReadScopeReturns403() throws Exception {
        String payload = """
                {
                  "storeId": "store-scl-01",
                  "items": [{ "productId": "p-001", "quantity": 2 }]
                }
                """;

        mockMvc.perform(post("/sales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read")
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, "idem-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));

        verifyNoInteractions(salesCrudClient);
    }

    @Test
    void postSalesWithSalesWriteScopeReturns202AndForwardsHeaders() throws Exception {
        Instant createdAt = Instant.parse("2026-12-10T22:00:00Z");
        when(salesCrudClient.createSale(
                any(CreateSaleRequest.class),
                eq("idem-key-001"),
                eq("corr-id-001"),
                eq("cashier-01")
        )).thenReturn(new CreateSaleResponse("sale-001", SaleStatus.PENDING, createdAt));

        String payload = """
                {
                  "storeId": "store-scl-01",
                  "items": [{ "productId": "p-001", "quantity": 2 }]
                }
                """;

        mockMvc.perform(post("/sales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Write")
                        .header(SecurityConstants.HEADER_DEV_USER, "cashier-01")
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, "idem-key-001")
                        .header(SecurityConstants.HEADER_CORRELATION_ID, "corr-id-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.saleId").value("sale-001"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-10T22:00:00Z"));

        verify(salesCrudClient).createSale(
                any(CreateSaleRequest.class),
                eq("idem-key-001"),
                eq("corr-id-001"),
                eq("cashier-01")
        );
    }

    @Test
    void postSalesForwardsOptionalEventTimeForLateSales() throws Exception {
        Instant lateEventTime = Instant.parse("2026-12-10T21:55:00Z");
        Instant createdAt = Instant.parse("2026-12-10T22:00:00Z");
        when(salesCrudClient.createSale(
                any(CreateSaleRequest.class),
                eq("idem-late-001"),
                eq("corr-late-001"),
                eq("cashier-01")
        )).thenReturn(new CreateSaleResponse("sale-late-001", SaleStatus.PENDING, createdAt));

        String payload = """
                {
                  "storeId": "store-scl-01",
                  "items": [{ "productId": "p-001", "quantity": 1 }],
                  "eventTime": "2026-12-10T21:55:00Z"
                }
                """;

        mockMvc.perform(post("/sales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Write")
                        .header(SecurityConstants.HEADER_DEV_USER, "cashier-01")
                        .header(SecurityConstants.HEADER_IDEMPOTENCY_KEY, "idem-late-001")
                        .header(SecurityConstants.HEADER_CORRELATION_ID, "corr-late-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.saleId").value("sale-late-001"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        verify(salesCrudClient).createSale(
                org.mockito.ArgumentMatchers.argThat(req ->
                        "store-scl-01".equals(req.storeId()) && lateEventTime.equals(req.eventTime())
                ),
                eq("idem-late-001"),
                eq("corr-late-001"),
                eq("cashier-01")
        );
    }

    @Test
    void getProcessedSalesFiltersOutNonProcessedRecordsDefensively() throws Exception {
        Instant eventTime = Instant.parse("2026-12-10T22:00:00Z");
        Instant processedAt = Instant.parse("2026-12-10T22:00:05Z");

        ProcessedSaleDto processed = new ProcessedSaleDto(
                "sale-ok",
                "store-scl-01",
                SaleStatus.PROCESSED,
                List.of(new SaleItemDetailDto("p-001", "Mechanical Keyboard", 2, BigDecimal.valueOf(45990))),
                BigDecimal.valueOf(91980),
                eventTime,
                processedAt
        );
        ProcessedSaleDto leakedPending = new ProcessedSaleDto(
                "sale-pending",
                "store-scl-01",
                SaleStatus.PENDING,
                List.of(),
                BigDecimal.ZERO,
                eventTime,
                null
        );
        ProcessedSaleDto leakedRejected = new ProcessedSaleDto(
                "sale-rejected",
                "store-scl-01",
                SaleStatus.REJECTED,
                List.of(),
                BigDecimal.ZERO,
                eventTime,
                null
        );

        when(salesCrudClient.getProcessedSales(anyString()))
                .thenReturn(List.of(processed, leakedPending, leakedRejected));

        mockMvc.perform(get("/sales")
                        .queryParam("status", "PROCESSED")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].saleId").value("sale-ok"))
                .andExpect(jsonPath("$[0].storeId").value("store-scl-01"))
                .andExpect(jsonPath("$[0].status").value("PROCESSED"))
                .andExpect(jsonPath("$[0].items[0].productId").value("p-001"))
                .andExpect(jsonPath("$[0].items[0].quantity").value(2))
                .andExpect(jsonPath("$[0].items[0].unitPrice").value(45990))
                .andExpect(jsonPath("$[0].total").value(91980))
                .andExpect(jsonPath("$[0].eventTime").value("2026-12-10T22:00:00Z"))
                .andExpect(jsonPath("$[0].processedAt").value("2026-12-10T22:00:05Z"));
    }

    @Test
    void getSalesWithPendingStatusReturns400AndDoesNotCallCrud() throws Exception {
        mockMvc.perform(get("/sales")
                        .queryParam("status", "PENDING")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(salesCrudClient);
    }

    @Test
    void getSaleStatusWithSalesReadScopeReturns200() throws Exception {
        when(salesCrudClient.getSaleStatus(eq("sale-001"), anyString()))
                .thenReturn(new SaleStatusResponse("sale-001", SaleStatus.PROCESSED, null));

        mockMvc.perform(get("/sales/sale-001/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saleId").value("sale-001"))
                .andExpect(jsonPath("$.status").value("PROCESSED"))
                .andExpect(jsonPath("$.reason").value(nullValue()));
    }

    @Test
    void postSalesWithInvalidPayloadReturns400() throws Exception {
        String invalidPayload = """
                {
                  "storeId": "",
                  "items": [{ "productId": "p-001", "quantity": 0 }]
                }
                """;

        mockMvc.perform(post("/sales")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Write")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(salesCrudClient);
    }

    @Test
    void getSaleStatusMapsDownstream404Cleanly() throws Exception {
        when(salesCrudClient.getSaleStatus(eq("missing-sale"), anyString()))
                .thenThrow(new DownstreamServiceException(HttpStatus.NOT_FOUND, "Sale not found", null));

        mockMvc.perform(get("/sales/missing-sale/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Sale not found"));
    }

    @Test
    void corsPreflightForPostSalesAllowsRequiredHeaders() throws Exception {
        mockMvc.perform(options("/sales")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(
                                HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS,
                                "authorization, content-type, idempotency-key, x-correlation-id, accept"
                        ))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));
    }

    @Test
    void correlationIdHeaderIsEchoedWhenProvidedAndGeneratedWhenMissing() throws Exception {
        when(salesCrudClient.getStores(anyString())).thenReturn(List.of(
                new StoreDto("store-scl-01", "Santiago Centro")
        ));

        mockMvc.perform(get("/stores")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read")
                        .header(SecurityConstants.HEADER_CORRELATION_ID, "corr-echo-123"))
                .andExpect(status().isOk())
                .andExpect(header().string(SecurityConstants.HEADER_CORRELATION_ID, "corr-echo-123"));

        verify(salesCrudClient).getStores("corr-echo-123");

        MvcResult generatedResult = mockMvc.perform(get("/stores")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer dev-token")
                        .header(SecurityConstants.HEADER_DEV_SCOPES, "Sales.Read"))
                .andExpect(status().isOk())
                .andExpect(header().string(SecurityConstants.HEADER_CORRELATION_ID, not(blankOrNullString())))
                .andReturn();

        String generatedCorrelationId = generatedResult.getResponse()
                .getHeader(SecurityConstants.HEADER_CORRELATION_ID);
        verify(salesCrudClient).getStores(generatedCorrelationId);
    }
}
