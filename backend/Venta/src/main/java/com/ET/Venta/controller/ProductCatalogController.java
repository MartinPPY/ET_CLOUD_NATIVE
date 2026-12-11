package com.ET.Venta.controller;

import com.ET.Venta.dto.ProductDto;
import com.ET.Venta.dto.ProductRequest;
import com.ET.Venta.service.CatalogService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/products")
@RequiredArgsConstructor
public class ProductCatalogController {

    private final CatalogService catalog;

    @GetMapping
    public List<ProductDto> allCatalogItems() {
        return catalog.listProducts();
    }

    @GetMapping("/{productId}")
    public ProductDto oneCatalogItem(@PathVariable String productId) {
        return catalog.getProduct(productId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDto registerCatalogItem(@Valid @RequestBody ProductRequest payload) {
        return catalog.createProduct(payload);
    }

    @PutMapping("/{productId}")
    public ProductDto modifyCatalogItem(@PathVariable String productId, @Valid @RequestBody ProductRequest payload) {
        return catalog.updateProduct(productId, payload);
    }

    @DeleteMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeCatalogItem(@PathVariable String productId) {
        catalog.deleteProduct(productId);
    }
}
