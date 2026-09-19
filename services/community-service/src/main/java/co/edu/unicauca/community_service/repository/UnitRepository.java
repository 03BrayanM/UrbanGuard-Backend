package co.edu.unicauca.community_service.repository;

import java.util.Optional;
import java.util.UUID;
import java.util.List;

import co.edu.unicauca.community_service.entity.Unit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UnitRepository extends JpaRepository<Unit, UUID> {
    Optional<Unit> findByIdAndComplex_Id(UUID id, UUID complexId);
    List<Unit> findAllByComplex_IdOrderByIdentifier(UUID complexId);
    Optional<Unit> findByComplex_IdAndNormalizedIdentifier(UUID complexId, String normalizedIdentifier);
}
