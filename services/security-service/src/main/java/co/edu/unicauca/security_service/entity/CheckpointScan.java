package co.edu.unicauca.security_service.entity;

import java.time.Instant;
import java.util.UUID;

public record CheckpointScan(UUID id, UUID executionId, UUID checkpointId, int position,
        Instant scannedAt, UUID tagAssignmentId) {}
