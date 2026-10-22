package co.edu.unicauca.security_service.entity;

import java.util.UUID;

public record OccurrenceCheckpoint(UUID occurrenceId, UUID checkpointId, int position,
        String name, boolean active) {}
