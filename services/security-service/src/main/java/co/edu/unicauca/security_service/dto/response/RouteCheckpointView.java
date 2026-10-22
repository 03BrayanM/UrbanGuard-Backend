package co.edu.unicauca.security_service.dto.response;

import java.util.UUID;

public record RouteCheckpointView(UUID checkpointId, int position, String name) {}
