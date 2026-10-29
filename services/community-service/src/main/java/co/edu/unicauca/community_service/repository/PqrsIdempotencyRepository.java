package co.edu.unicauca.community_service.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.PqrsIdempotency;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PqrsIdempotencyRepository extends JpaRepository<PqrsIdempotency, UUID> {
    Optional<PqrsIdempotency> findByComplexIdAndAuthorIdAndIdempotencyKey(
            UUID complexId, UUID authorId, String idempotencyKey);

    @Modifying
    @Query("delete from PqrsIdempotency p where p.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
