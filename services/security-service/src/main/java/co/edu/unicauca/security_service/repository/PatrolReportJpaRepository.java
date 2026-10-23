package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PatrolReportEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatrolReportJpaRepository extends JpaRepository<PatrolReportEntity, UUID> {
    Optional<PatrolReportEntity> findByIdAndComplexId(UUID id, UUID complexId);
}
