package com.ET.Venta.repository;

import com.ET.Venta.entity.ProductEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<ProductEntity, String> {

    List<ProductEntity> findAllByOrderByIdAsc();

    Optional<ProductEntity> findBySku(String sku);

    boolean existsBySku(String sku);
}
