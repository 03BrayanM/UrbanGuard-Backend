package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record PatrolOccurrenceView(UUID occurrenceId, UUID routeId, String routeName,
        Instant scheduledAt, Instant earliestStartAt, Instant deadlineAt,
        int pointsExpected, String status, boolean available, UUID executionId, Instant serverTime) {}
