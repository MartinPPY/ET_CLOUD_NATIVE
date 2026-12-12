package com.ET.Venta.repository;

import com.ET.Venta.entity.StoreEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StoreRepository extends JpaRepository<StoreEntity, String> {

    List<StoreEntity> findAllByOrderByIdAsc();
}
