package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record PatrolComplianceSummaryResponse(UUID occurrenceId, UUID routeId, String routeName,
        Instant scheduledAt, Instant deadlineAt, String status, PatrolCompliance compliance,
        int expectedCheckpoints, int completedCheckpoints, UUID guardId, Instant startedAt,
        Instant completedAt) {}
