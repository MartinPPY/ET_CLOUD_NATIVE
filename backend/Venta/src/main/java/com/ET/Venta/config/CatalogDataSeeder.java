package com.ET.Venta.config;

import com.ET.Venta.entity.ProductEntity;
import com.ET.Venta.entity.StoreEntity;
import com.ET.Venta.repository.ProductRepository;
import com.ET.Venta.repository.StoreRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
public class CatalogDataSeeder implements ApplicationRunner {

    private final StoreRepository storeRepository;
    private final ProductRepository productRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedStores();
        seedProducts();
    }

    private void seedStores() {
        List<StoreEntity> defaultStores = List.of(
                StoreEntity.builder().id("store-scl-01").name("Santiago Centro").build(),
                StoreEntity.builder().id("store-vap-01").name("Valparaíso").build(),
                StoreEntity.builder().id("store-ccp-01").name("Concepción").build()
        );

        int inserted = 0;
        for (StoreEntity store : defaultStores) {
            if (!storeRepository.existsById(store.getId())) {
                storeRepository.save(store);
                inserted++;
            }
        }
        if (inserted > 0) {
            log.info("Seeded {} initial stores", inserted);
        }
    }

    private void seedProducts() {
        List<ProductEntity> defaultProducts = List.of(
                ProductEntity.builder()
                        .id("p-001")
                        .sku("KB-MEC-01")
                        .name("Teclado mecánico")
                        .description("Switches táctiles, layout ES.")
                        .price(45990)
                        .stock(12)
                        .imageUrl(null)
                        .build(),
                ProductEntity.builder()
                        .id("p-002")
                        .sku("MS-ERG-02")
                        .name("Mouse ergonómico")
                        .description("Inalámbrico, 6 botones.")
                        .price(19990)
                        .stock(30)
                        .imageUrl(null)
                        .build(),
                ProductEntity.builder()
                        .id("p-003")
                        .sku("MN-27-QHD")
                        .name("Monitor 27\" QHD")
                        .description("Panel IPS 75 Hz.")
                        .price(189990)
                        .stock(5)
                        .imageUrl(null)
                        .build(),
                ProductEntity.builder()
                        .id("p-004")
                        .sku("HS-USB-04")
                        .name("Audífonos USB")
                        .description("Micrófono con cancelación de ruido.")
                        .price(29990)
                        .stock(18)
                        .imageUrl(null)
                        .build(),
                ProductEntity.builder()
                        .id("p-005")
                        .sku("CM-HD-05")
                        .name("Cámara web HD")
                        .description("1080p, enfoque automático.")
                        .price(34990)
                        .stock(9)
                        .imageUrl(null)
                        .build(),
                ProductEntity.builder()
                        .id("p-006")
                        .sku("HUB-C-06")
                        .name("Hub USB-C 7 en 1")
                        .description("HDMI, USB 3.0, lector SD.")
                        .price(24990)
                        .stock(0)
                        .imageUrl(null)
                        .build(),
                ProductEntity.builder()
                        .id("p-999")
                        .sku("TEST-INVALID")
                        .name("Producto de prueba inválido")
                        .description("Precio 0: la venta será rechazada (demo).")
                        .price(0)
                        .stock(99)
                        .imageUrl(null)
                        .build()
        );

        int inserted = 0;
        for (ProductEntity product : defaultProducts) {
            if (!productRepository.existsById(product.getId())) {
                productRepository.save(product);
                inserted++;
            }
        }
        if (inserted > 0) {
            log.info("Seeded {} initial products", inserted);
        }
    }
}
