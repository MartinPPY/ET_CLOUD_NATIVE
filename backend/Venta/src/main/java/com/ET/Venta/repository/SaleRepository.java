package com.ET.Venta.repository;

import com.ET.Venta.entity.SaleEntity;
import com.ET.Venta.entity.SaleStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SaleRepository extends JpaRepository<SaleEntity, String> {

    Optional<SaleEntity> findByIdempotencyKey(String idempotencyKey);

    List<SaleEntity> findByStatusOrderByProcessedAtDesc(SaleStatus status);
}
