package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PatrolRouteView(UUID routeId, UUID complexId, String name, String description,
        boolean active, List<RouteCheckpointView> checkpoints, List<RouteScheduleView> schedules,
        Instant createdAt, UUID createdBy) {}
