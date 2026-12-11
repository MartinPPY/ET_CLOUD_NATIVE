package com.ET.Venta.controller;

import com.ET.Venta.dto.CreateSaleRequest;
import com.ET.Venta.dto.CreateSaleResponse;
import com.ET.Venta.dto.ProcessedSaleResponse;
import com.ET.Venta.dto.SaleStatusResponse;
import com.ET.Venta.entity.SaleStatus;
import com.ET.Venta.service.SaleService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/sales")
@RequiredArgsConstructor
public class SaleController {

    private final SaleService saleService;

    @PostMapping
    public ResponseEntity<CreateSaleResponse> acceptSale(
            @Valid @RequestBody CreateSaleRequest payload,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(value = "X-User-Id", required = false) String actorId
    ) {
        CreateSaleResponse created = saleService.createSale(payload, idempotencyKey, correlationId, actorId);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(created);
    }

    @GetMapping("/{saleId}/status")
    public SaleStatusResponse fetchSaleStatus(@PathVariable String saleId) {
        return saleService.getSaleStatus(saleId);
    }

    @GetMapping
    public List<ProcessedSaleResponse> queryPanelSales(
            @RequestParam(name = "status", defaultValue = "PROCESSED") SaleStatus status
    ) {
        return saleService.listProcessedSales(status);
    }
}
