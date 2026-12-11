package com.ET.Administrador.controller;

import com.ET.Administrador.dto.CreateSaleRequest;
import com.ET.Administrador.dto.CreateSaleResponse;
import com.ET.Administrador.dto.ProcessedSaleDto;
import com.ET.Administrador.dto.SaleStatusResponse;
import com.ET.Administrador.security.SecurityConstants;
import com.ET.Administrador.service.BffSalesService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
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
public class SalesController {

    private final BffSalesService bffSalesService;

    public SalesController(BffSalesService bffSalesService) {
        this.bffSalesService = bffSalesService;
    }

    @PostMapping
    public ResponseEntity<CreateSaleResponse> createSale(
            @Valid @RequestBody CreateSaleRequest request,
            @RequestHeader(value = SecurityConstants.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestHeader(value = SecurityConstants.HEADER_CORRELATION_ID, required = false) String correlationId,
            Authentication authentication
    ) {
        CreateSaleResponse response = bffSalesService.createSale(
                request,
                idempotencyKey,
                correlationId,
                authentication
        );
        return ResponseEntity.accepted().body(response);
    }

    @GetMapping("/{saleId}/status")
    public ResponseEntity<SaleStatusResponse> getSaleStatus(
            @PathVariable String saleId,
            @RequestHeader(value = SecurityConstants.HEADER_CORRELATION_ID, required = false) String correlationId
    ) {
        return ResponseEntity.ok(bffSalesService.getSaleStatus(saleId, correlationId));
    }

    @GetMapping
    public ResponseEntity<List<ProcessedSaleDto>> getProcessedSales(
            @RequestParam(name = "status", required = false) String status,
            @RequestHeader(value = SecurityConstants.HEADER_CORRELATION_ID, required = false) String correlationId
    ) {
        return ResponseEntity.ok(bffSalesService.getProcessedSales(status, correlationId));
    }
}
