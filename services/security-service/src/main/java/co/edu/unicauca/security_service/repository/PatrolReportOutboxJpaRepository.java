package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PatrolReportOutboxEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatrolReportOutboxJpaRepository extends JpaRepository<PatrolReportOutboxEntity, UUID> { }
