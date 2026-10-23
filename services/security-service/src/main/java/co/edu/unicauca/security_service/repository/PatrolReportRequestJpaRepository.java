package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PatrolReportRequestEntity;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface PatrolReportRequestJpaRepository extends JpaRepository<PatrolReportRequestEntity, UUID> {
    @Modifying
    @Transactional
    @Query("delete from PatrolReportRequestEntity r where r.status = 'COMPLETED' and r.expiresAt < :now")
    int deleteCompletedExpired(Instant now);
}
