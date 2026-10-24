package co.edu.unicauca.security_service.entity;

import java.time.Instant;
import java.util.UUID;

public record PatrolExecution(UUID id, UUID occurrenceId, UUID complexId, UUID guardId,
        Instant startedAt, Instant completedAt, String completionReason) {}
