package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PatrolEventOutboxJpaRepository extends JpaRepository<PatrolEventOutboxEntity, UUID> {
    @Query("""
            select event from PatrolEventOutboxEntity event
            where event.publishedAt is null
              and (event.claimUntil is null or event.claimUntil < :now)
            order by event.createdAt, event.eventId
            """)
    List<PatrolEventOutboxEntity> findPending(@Param("now") Instant now, Pageable pageable);
}
