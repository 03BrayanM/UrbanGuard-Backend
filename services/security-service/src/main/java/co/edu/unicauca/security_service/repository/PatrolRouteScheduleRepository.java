package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PatrolRouteSchedule;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatrolRouteScheduleRepository extends JpaRepository<PatrolRouteSchedule, UUID> {
    List<PatrolRouteSchedule> findByRouteId(UUID routeId);
    void deleteByRouteId(UUID routeId);
}
