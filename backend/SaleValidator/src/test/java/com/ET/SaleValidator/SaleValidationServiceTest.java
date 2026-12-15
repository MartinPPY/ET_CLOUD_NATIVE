package com.ET.SaleValidator;

import static org.assertj.core.api.Assertions.assertThat;

import com.ET.SaleValidator.config.AppValidatorProperties;
import com.ET.SaleValidator.service.SaleValidationService;
import com.ET.SaleValidator.service.ValidationOutcome;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SaleValidationServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-14T02:00:00Z");

    private SaleValidationService service;

    @BeforeEach
    void setUp() {
        AppValidatorProperties properties = new AppValidatorProperties();
        service = new SaleValidationService(
                new ObjectMapper(),
                properties,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void acceptsAndNormalizesValidRawSaleWithoutComputingTotal() {
        String rawJson = """
                {
                  "eventId": "  evt-001  ",
                  "saleId": "  sale-001  ",
                  "correlationId": "  corr-001 ",
                  "storeId": " store-scl-01 ",
                  "eventTime": "2026-12-14T01:59:55Z",
                  "items": [
                    { "productId": " p-001 ", "productName": "  Teclado mecánico ", "quantity": 2, "unitPrice": 45990 }
                  ]
                }
                """;

        ValidationOutcome outcome = service.validate("sale-001", rawJson, null, null, "ventas-raw");

        assertThat(outcome.valid()).isTrue();
        assertThat(outcome.dlqEvent()).isNull();
        assertThat(outcome.rejectedEvent()).isNull();
        assertThat(outcome.validatedEvent().eventId()).isEqualTo("evt-001");
        assertThat(outcome.validatedEvent().saleId()).isEqualTo("sale-001");
        assertThat(outcome.validatedEvent().correlationId()).isEqualTo("corr-001");
        assertThat(outcome.validatedEvent().storeId()).isEqualTo("store-scl-01");
        assertThat(outcome.validatedEvent().eventTime()).isEqualTo(Instant.parse("2026-12-14T01:59:55Z"));
        assertThat(outcome.validatedEvent().validatedAt()).isEqualTo(FIXED_NOW);
        assertThat(outcome.validatedEvent().items()).hasSize(1);
        assertThat(outcome.validatedEvent().items().get(0).productId()).isEqualTo("p-001");
        assertThat(outcome.validatedEvent().items().get(0).productName()).isEqualTo("Teclado mecánico");
    }

    @Test
    void rejectsZeroUnitPriceProductAndProducesDlqAndCorrelatableRejection() {
        String rawJson = """
                {
                  "eventId": "evt-999",
                  "saleId": "sale-999",
                  "correlationId": "corr-999",
                  "storeId": "store-vap-01",
                  "eventTime": "2026-12-14T01:59:55Z",
                  "items": [
                    { "productId": "p-999", "productName": "Producto de prueba inválido", "quantity": 1, "unitPrice": 0 }
                  ]
                }
                """;

        ValidationOutcome outcome = service.validate("sale-999", rawJson, null, null, "ventas-raw");

        assertThat(outcome.valid()).isFalse();
        assertThat(outcome.validatedEvent()).isNull();
        assertThat(outcome.dlqEvent()).isNotNull();
        assertThat(outcome.dlqEvent().saleId()).isEqualTo("sale-999");
        assertThat(outcome.dlqEvent().errors()).anyMatch(err -> err.contains("unit price") && err.contains("p-999"));
        assertThat(outcome.rejectedEvent()).isNotNull();
        assertThat(outcome.rejectedEvent().saleId()).isEqualTo("sale-999");
        assertThat(outcome.rejectedEvent().correlationId()).isEqualTo("corr-999");
        assertThat(outcome.rejectedEvent().stage()).isEqualTo("VALIDATION");
        assertThat(outcome.rejectedEvent().reason()).contains("p-999");
    }

    @Test
    void rejectsFutureSkewedTimestampAndMissingQuantity() {
        String rawJson = """
                {
                  "eventId": "evt-002",
                  "saleId": "sale-002",
                  "storeId": "store-scl-01",
                  "eventTime": "2026-12-14T03:00:00Z",
                  "items": [
                    { "productId": "p-001", "quantity": 0, "unitPrice": 45990 }
                  ]
                }
                """;

        ValidationOutcome outcome = service.validate("sale-002", rawJson, "corr-header", null, "ventas-raw");

        assertThat(outcome.valid()).isFalse();
        assertThat(outcome.dlqEvent().errors())
                .anyMatch(err -> err.contains("maxFutureSkew"))
                .anyMatch(err -> err.contains("quantity"));
        assertThat(outcome.rejectedEvent()).isNotNull();
        assertThat(outcome.rejectedEvent().correlationId()).isEqualTo("corr-header");
    }

    @Test
    void sendsMalformedJsonToDlqAndCorrelatesRejectionUsingRecordKey() {
        ValidationOutcome outcome = service.validate(
                "sale-corrupt-1",
                "{not-valid-json",
                "corr-corrupt",
                "evt-corrupt",
                "ventas-raw"
        );

        assertThat(outcome.valid()).isFalse();
        assertThat(outcome.dlqEvent()).isNotNull();
        assertThat(outcome.dlqEvent().rawPayload()).isEqualTo("{not-valid-json");
        assertThat(outcome.dlqEvent().errors()).anyMatch(err -> err.contains("Malformed JSON"));
        assertThat(outcome.rejectedEvent()).isNotNull();
        assertThat(outcome.rejectedEvent().saleId()).isEqualTo("sale-corrupt-1");
        assertThat(outcome.rejectedEvent().correlationId()).isEqualTo("corr-corrupt");
    }

    @Test
    void sendsMalformedJsonWithoutKeyOnlyToDlq() {
        ValidationOutcome outcome = service.validate(null, "not-json", null, null, "ventas-raw");

        assertThat(outcome.valid()).isFalse();
        assertThat(outcome.dlqEvent()).isNotNull();
        assertThat(outcome.rejectedEvent()).isNull();
    }
}
