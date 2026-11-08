package co.edu.unicauca.community_service.repository;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.List;

import co.edu.unicauca.community_service.entity.Unit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UnitRepository extends JpaRepository<Unit, UUID> {
    Optional<Unit> findByIdAndComplex_Id(UUID id, UUID complexId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select unit from Unit unit where unit.id = :id and unit.complex.id = :complexId")
    Optional<Unit> findByIdAndComplex_IdForUpdate(
            @Param("id") UUID id, @Param("complexId") UUID complexId);
    List<Unit> findAllByComplex_IdOrderByIdentifier(UUID complexId);
    Optional<Unit> findByComplex_IdAndNormalizedIdentifier(UUID complexId, String normalizedIdentifier);
    long countByComplex_Id(UUID complexId);

    @Query(value = """
            SELECT MAX(CAST(identifier AS NUMERIC))
            FROM units
            WHERE complex_id = :complexId
              AND identifier ~ '^[0-9]+$'
            """, nativeQuery = true)
    BigDecimal findMaxNumericIdentifier(@Param("complexId") UUID complexId);
}
