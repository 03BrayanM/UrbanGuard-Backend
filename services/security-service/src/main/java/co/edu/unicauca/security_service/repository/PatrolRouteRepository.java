package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PatrolRoute;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatrolRouteRepository extends JpaRepository<PatrolRoute, UUID> {
    List<PatrolRoute> findByComplexIdOrderByCreatedAtDescIdDesc(UUID complexId);
    List<PatrolRoute> findByActiveTrueAndArchivedFalse();
    List<PatrolRoute> findByComplexIdAndArchivedFalseOrderByCreatedAtDescIdDesc(UUID complexId);
    Optional<PatrolRoute> findByIdAndComplexId(UUID id, UUID complexId);
}
