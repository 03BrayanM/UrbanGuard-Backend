package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.RouteCheckpoint;
import co.edu.unicauca.security_service.entity.RouteCheckpointId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RouteCheckpointRepository extends JpaRepository<RouteCheckpoint, RouteCheckpointId> {
    List<RouteCheckpoint> findByRouteIdOrderByPositionAsc(UUID routeId);
}
