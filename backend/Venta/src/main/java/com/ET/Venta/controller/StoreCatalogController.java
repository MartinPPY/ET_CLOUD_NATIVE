package com.ET.Venta.controller;

import com.ET.Venta.dto.StoreDto;
import com.ET.Venta.dto.StoreRequest;
import com.ET.Venta.service.CatalogService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/stores")
@RequiredArgsConstructor
public class StoreCatalogController {

    private final CatalogService catalog;

    @GetMapping
    public List<StoreDto> allBranches() {
        return catalog.listStores();
    }

    @GetMapping("/{storeId}")
    public StoreDto oneBranch(@PathVariable String storeId) {
        return catalog.getStore(storeId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StoreDto registerBranch(@Valid @RequestBody StoreRequest payload) {
        return catalog.createStore(payload);
    }

    @PutMapping("/{storeId}")
    public StoreDto renameBranch(@PathVariable String storeId, @Valid @RequestBody StoreRequest payload) {
        return catalog.updateStore(storeId, payload);
    }

    @DeleteMapping("/{storeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeBranch(@PathVariable String storeId) {
        catalog.deleteStore(storeId);
    }
}
