package com.ET.Administrador.controller;

import com.ET.Administrador.dto.ProductDto;
import com.ET.Administrador.dto.StoreDto;
import com.ET.Administrador.security.SecurityConstants;
import com.ET.Administrador.service.BffSalesService;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CatalogController {

    private final BffSalesService bffSalesService;

    public CatalogController(BffSalesService bffSalesService) {
        this.bffSalesService = bffSalesService;
    }

    @GetMapping("/stores")
    public ResponseEntity<List<StoreDto>> getStores(
            @RequestHeader(value = SecurityConstants.HEADER_CORRELATION_ID, required = false) String correlationId
    ) {
        return ResponseEntity.ok(bffSalesService.getStores(correlationId));
    }

    @GetMapping("/products")
    public ResponseEntity<List<ProductDto>> getProducts(
            @RequestHeader(value = SecurityConstants.HEADER_CORRELATION_ID, required = false) String correlationId
    ) {
        return ResponseEntity.ok(bffSalesService.getProducts(correlationId));
    }
}
