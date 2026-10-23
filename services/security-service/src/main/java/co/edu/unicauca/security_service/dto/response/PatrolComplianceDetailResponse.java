package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PatrolComplianceDetailResponse(UUID occurrenceId, UUID routeId, String routeName,
        Instant scheduledAt, Instant earliestStartAt, Instant deadlineAt, String status,
        PatrolCompliance compliance, int expectedCheckpoints, int completedCheckpoints,
        UUID guardId, Instant startedAt, Instant completedAt,
        List<PatrolComplianceCheckpointResponse> checkpoints) {}
