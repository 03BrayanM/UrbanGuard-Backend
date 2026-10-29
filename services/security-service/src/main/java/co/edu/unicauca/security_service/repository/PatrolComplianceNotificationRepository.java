package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PatrolComplianceNotificationEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatrolComplianceNotificationRepository extends JpaRepository<PatrolComplianceNotificationEntity, UUID> {
    boolean existsByComplexIdAndOccurrenceIdAndType(UUID complexId, UUID occurrenceId, String type);
}
