package com.ET.Venta.service;

import com.ET.Venta.dto.ProductDto;
import com.ET.Venta.dto.ProductRequest;
import com.ET.Venta.dto.StoreDto;
import com.ET.Venta.dto.StoreRequest;
import com.ET.Venta.entity.ProductEntity;
import com.ET.Venta.entity.StoreEntity;
import com.ET.Venta.exception.ConflictException;
import com.ET.Venta.exception.ResourceNotFoundException;
import com.ET.Venta.repository.ProductRepository;
import com.ET.Venta.repository.StoreRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CatalogService {

    private final StoreRepository storeRepository;
    private final ProductRepository productRepository;

    @Transactional(readOnly = true)
    public List<StoreDto> listStores() {
        return storeRepository.findAllByOrderByIdAsc()
                .stream()
                .map(this::toStoreDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public StoreDto getStore(String id) {
        StoreEntity store = storeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Store not found: " + id));
        return toStoreDto(store);
    }

    @Transactional
    public StoreDto createStore(StoreRequest request) {
        String id = hasText(request.id()) ? request.id().trim() : "store-" + UUID.randomUUID();
        if (storeRepository.existsById(id)) {
            throw new ConflictException("Store already exists with id: " + id);
        }
        StoreEntity saved = storeRepository.save(StoreEntity.builder()
                .id(id)
                .name(request.name().trim())
                .build());
        return toStoreDto(saved);
    }

    @Transactional
    public StoreDto updateStore(String id, StoreRequest request) {
        StoreEntity store = storeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Store not found: " + id));
        store.setName(request.name().trim());
        return toStoreDto(storeRepository.save(store));
    }

    @Transactional
    public void deleteStore(String id) {
        if (!storeRepository.existsById(id)) {
            throw new ResourceNotFoundException("Store not found: " + id);
        }
        storeRepository.deleteById(id);
    }

    @Transactional(readOnly = true)
    public List<ProductDto> listProducts() {
        return productRepository.findAllByOrderByIdAsc()
                .stream()
                .map(this::toProductDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductDto getProduct(String id) {
        ProductEntity product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
        return toProductDto(product);
    }

    @Transactional
    public ProductDto createProduct(ProductRequest request) {
        String id = hasText(request.id()) ? request.id().trim() : "p-" + UUID.randomUUID();
        String sku = request.sku().trim();

        if (productRepository.existsById(id)) {
            throw new ConflictException("Product already exists with id: " + id);
        }
        if (productRepository.existsBySku(sku)) {
            throw new ConflictException("Product already exists with sku: " + sku);
        }

        ProductEntity saved = productRepository.save(ProductEntity.builder()
                .id(id)
                .sku(sku)
                .name(request.name().trim())
                .description(request.description())
                .price(request.price())
                .stock(request.stock())
                .imageUrl(request.imageUrl())
                .build());
        return toProductDto(saved);
    }

    @Transactional
    public ProductDto updateProduct(String id, ProductRequest request) {
        ProductEntity product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));

        String newSku = request.sku().trim();
        productRepository.findBySku(newSku)
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new ConflictException("Product already exists with sku: " + newSku);
                });

        product.setSku(newSku);
        product.setName(request.name().trim());
        product.setDescription(request.description());
        product.setPrice(request.price());
        product.setStock(request.stock());
        product.setImageUrl(request.imageUrl());
        return toProductDto(productRepository.save(product));
    }

    @Transactional
    public void deleteProduct(String id) {
        if (!productRepository.existsById(id)) {
            throw new ResourceNotFoundException("Product not found: " + id);
        }
        productRepository.deleteById(id);
    }

    private StoreDto toStoreDto(StoreEntity entity) {
        return new StoreDto(entity.getId(), entity.getName());
    }

    private ProductDto toProductDto(ProductEntity entity) {
        return new ProductDto(
                entity.getId(),
                entity.getSku(),
                entity.getName(),
                entity.getDescription(),
                entity.getPrice(),
                entity.getStock(),
                entity.getImageUrl()
        );
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
