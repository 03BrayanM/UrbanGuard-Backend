package co.edu.unicauca.security_service.entity;

import java.time.Instant;
import java.util.UUID;

public record PatrolOccurrence(UUID id, UUID complexId, UUID routeId, String routeName,
        Instant scheduledAt, Instant earliestStartAt, Instant deadlineAt,
        Instant createdAt, UUID createdBy) {
    public PatrolOccurrence withDeadline(Instant value) {
        return new PatrolOccurrence(id, complexId, routeId, routeName,
                scheduledAt, earliestStartAt, value, createdAt, createdBy);
    }
}
