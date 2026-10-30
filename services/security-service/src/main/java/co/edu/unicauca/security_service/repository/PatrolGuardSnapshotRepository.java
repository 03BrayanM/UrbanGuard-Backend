package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PatrolGuardSnapshot;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatrolGuardSnapshotRepository extends JpaRepository<PatrolGuardSnapshot, UUID> {
}
