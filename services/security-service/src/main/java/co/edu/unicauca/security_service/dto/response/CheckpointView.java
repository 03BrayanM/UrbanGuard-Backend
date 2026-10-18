package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record CheckpointView(UUID checkpointId, String name, String description, String location,
        boolean active, CurrentTag currentTag, Instant createdAt, Instant updatedAt) {}
