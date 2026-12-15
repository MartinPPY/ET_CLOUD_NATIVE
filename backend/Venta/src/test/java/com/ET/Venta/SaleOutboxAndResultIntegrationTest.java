package com.ET.Venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ET.Venta.dto.CreateSaleResponse;
import com.ET.Venta.entity.OutboxEventEntity;
import com.ET.Venta.entity.OutboxStatus;
import com.ET.Venta.entity.SaleEntity;
import com.ET.Venta.entity.SaleStatus;
import com.ET.Venta.event.SaleProcessedEvent;
import com.ET.Venta.event.SaleProcessedItemEvent;
import com.ET.Venta.event.SaleRawEvent;
import com.ET.Venta.event.SaleRejectedEvent;
import com.ET.Venta.repository.OutboxEventRepository;
import com.ET.Venta.repository.SaleRepository;
import com.ET.Venta.service.SaleResultService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
class SaleOutboxAndResultIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SaleRepository saleRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private SaleResultService saleResultService;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        outboxEventRepository.deleteAll();
        saleRepository.deleteAll();
    }

    @Test
    void seededCatalogIsAvailable() throws Exception {
        mockMvc.perform(get("/stores"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(3))));

        mockMvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(6))));
    }

    @Test
    void acceptingSalePersistsPendingSaleAndOutboxAtomicallyWithIdempotency() throws Exception {
        String idempotencyKey = "idem-" + UUID.randomUUID();
        String correlationId = "corr-" + UUID.randomUUID();
        String requestJson = """
                {
                  "storeId": "store-scl-01",
                  "items": [
                    { "productId": "p-001", "quantity": 2 }
                  ]
                }
                """;

        MvcResult first = mockMvc.perform(post("/sales")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", idempotencyKey)
                        .header("X-Correlation-Id", correlationId)
                        .content(requestJson))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        CreateSaleResponse created = objectMapper.readValue(
                first.getResponse().getContentAsString(),
                CreateSaleResponse.class
        );

        // Retry with same Idempotency-Key must return exact same sale without duplicating DB/outbox rows
        mockMvc.perform(post("/sales")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", idempotencyKey)
                        .content(requestJson))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.saleId").value(created.saleId()));

        assertThat(saleRepository.count()).isEqualTo(1);
        assertThat(outboxEventRepository.count()).isEqualTo(1);

        SaleEntity storedSale = saleRepository.findById(created.saleId()).orElseThrow();
        assertThat(storedSale.getStatus()).isEqualTo(SaleStatus.PENDING);
        assertThat(storedSale.getTotal()).isNull();
        assertThat(storedSale.getCorrelationId()).isEqualTo(correlationId);

        OutboxEventEntity outbox = outboxEventRepository.findAll().get(0);
        assertThat(outbox.getTopic()).isEqualTo("ventas-raw");
        assertThat(outbox.getAggregateId()).isEqualTo(created.saleId());
        assertThat(outbox.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(outbox.getCorrelationId()).isEqualTo(correlationId);
        SaleRawEvent rawEvent = objectMapper.readValue(outbox.getPayload(), SaleRawEvent.class);
        assertThat(rawEvent.eventId()).isEqualTo(outbox.getId());
        assertThat(rawEvent.saleId()).isEqualTo(created.saleId());
        assertThat(rawEvent.correlationId()).isEqualTo(correlationId);

        // Panel query must NOT expose PENDING sales and must reject status=PENDING filter
        mockMvc.perform(get("/sales").param("status", "PROCESSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(get("/sales").param("status", "PENDING"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void processedAndRejectedEventsUpdateStateAndPanelOnlyReturnsProcessed() throws Exception {
        String firstBody = """
                { "storeId": "store-scl-01", "items": [{ "productId": "p-001", "quantity": 2 }] }
                """;
        String secondBody = """
                { "storeId": "store-vap-01", "items": [{ "productId": "p-999", "quantity": 1 }] }
                """;

        CreateSaleResponse saleOk = objectMapper.readValue(
                mockMvc.perform(post("/sales")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "idem-ok")
                                .content(firstBody))
                        .andExpect(status().isAccepted())
                        .andReturn().getResponse().getContentAsString(),
                CreateSaleResponse.class
        );

        CreateSaleResponse saleBad = objectMapper.readValue(
                mockMvc.perform(post("/sales")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "idem-bad")
                                .content(secondBody))
                        .andExpect(status().isAccepted())
                        .andReturn().getResponse().getContentAsString(),
                CreateSaleResponse.class
        );

        SaleProcessedEvent processedEvent = new SaleProcessedEvent(
                saleOk.saleId(),
                "corr-processed-1",
                "store-scl-01",
                List.of(new SaleProcessedItemEvent("p-001", "Teclado mecánico", 2, 45990)),
                91980,
                Instant.parse("2026-12-10T23:00:05Z")
        );
        saleResultService.handleProcessedSale(processedEvent, objectMapper.writeValueAsString(processedEvent));

        SaleRejectedEvent rejectedEvent = new SaleRejectedEvent(
                saleBad.saleId(),
                "corr-rejected-1",
                "Invalid unit price for p-999",
                Instant.parse("2026-12-10T23:00:06Z")
        );
        saleResultService.handleRejectedSale(rejectedEvent, objectMapper.writeValueAsString(rejectedEvent));

        mockMvc.perform(get("/sales/{id}/status", saleOk.saleId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));

        mockMvc.perform(get("/sales/{id}/status", saleBad.saleId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reason").value("Invalid unit price for p-999"));

        // Panel query strictly returns ONLY status=PROCESSED
        mockMvc.perform(get("/sales").param("status", "PROCESSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].saleId").value(saleOk.saleId()))
                .andExpect(jsonPath("$[0].status").value("PROCESSED"))
                .andExpect(jsonPath("$[0].items[0].name").value("Teclado mecánico"))
                .andExpect(jsonPath("$[0].total").value(91980));
    }

    @Test
    void lateSalePreservesCustomEventTimeInOutboxAndProcessedPanel() throws Exception {
        Instant lateEventTime = Instant.parse("2026-12-10T21:55:00Z");
        String requestJson = """
                {
                  "storeId": "store-scl-01",
                  "items": [{ "productId": "p-001", "quantity": 1 }],
                  "eventTime": "2026-12-10T21:55:00Z"
                }
                """;

        CreateSaleResponse created = objectMapper.readValue(
                mockMvc.perform(post("/sales")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "idem-late-1")
                                .content(requestJson))
                        .andExpect(status().isAccepted())
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andReturn().getResponse().getContentAsString(),
                CreateSaleResponse.class
        );

        OutboxEventEntity outbox = outboxEventRepository.findAll().get(0);
        SaleRawEvent rawEvent = objectMapper.readValue(outbox.getPayload(), SaleRawEvent.class);
        assertThat(rawEvent.eventTime()).isEqualTo(lateEventTime);

        SaleProcessedEvent processedEvent = new SaleProcessedEvent(
                created.saleId(),
                "corr-late-1",
                "store-scl-01",
                List.of(new SaleProcessedItemEvent("p-001", "Teclado mecánico", 1, 45990)),
                45990,
                Instant.parse("2026-12-10T22:00:05Z")
        );
        saleResultService.handleProcessedSale(processedEvent, objectMapper.writeValueAsString(processedEvent));

        mockMvc.perform(get("/sales").param("status", "PROCESSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].saleId").value(created.saleId()))
                .andExpect(jsonPath("$[0].eventTime").value("2026-12-10T21:55:00Z"));
    }
}
