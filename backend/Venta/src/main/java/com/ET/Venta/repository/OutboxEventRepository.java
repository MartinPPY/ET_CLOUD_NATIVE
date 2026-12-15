package com.ET.Venta.repository;

import com.ET.Venta.entity.OutboxEventEntity;
import com.ET.Venta.entity.OutboxStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, String> {

    /**
     * Events still to be published whose backoff has elapsed. Rows created before next_attempt_at existed
     * (null) are due immediately.
     */
    @Query("""
            select e from OutboxEventEntity e
            where e.status in :statuses
              and (e.nextAttemptAt is null or e.nextAttemptAt <= :now)
            order by e.createdAt asc
            """)
    List<OutboxEventEntity> findDueForPublishing(
            @Param("statuses") Collection<OutboxStatus> statuses,
            @Param("now") Instant now,
            Pageable pageable
    );

    List<OutboxEventEntity> findByAggregateId(String aggregateId);
}
