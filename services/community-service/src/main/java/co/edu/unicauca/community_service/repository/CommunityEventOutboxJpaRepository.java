package co.edu.unicauca.community_service.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.CommunityEventOutboxEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommunityEventOutboxJpaRepository extends JpaRepository<CommunityEventOutboxEntity, UUID> {
    @Query("""
            select event from CommunityEventOutboxEntity event
            where event.publishedAt is null
              and (event.claimUntil is null or event.claimUntil < :now)
            order by event.createdAt, event.eventId
            """)
    List<CommunityEventOutboxEntity> findPending(@Param("now") Instant now, Pageable pageable);
}
