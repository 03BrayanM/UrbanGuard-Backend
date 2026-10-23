package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PatrolExecutionView(UUID executionId, UUID occurrenceId, UUID routeId, String routeName,
        Instant scheduledAt, Instant earliestStartAt, Instant deadlineAt, Instant startedAt,
        Instant completedAt, String completionReason, String status, Instant serverTime,
        int pointsCompleted, int pointsExpected,
        PatrolPointView expectedCheckpoint, List<PatrolPointView> checkpoints) {}
