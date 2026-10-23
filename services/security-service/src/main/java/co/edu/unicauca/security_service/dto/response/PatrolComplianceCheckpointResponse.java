package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record PatrolComplianceCheckpointResponse(UUID checkpointId, int position, String name,
        Instant scannedAt) {}
