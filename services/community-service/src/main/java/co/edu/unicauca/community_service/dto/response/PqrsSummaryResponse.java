package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;

public record PqrsSummaryResponse(UUID id, PqrsType type, String subject,
        PqrsStatus status, Instant createdAt) {
    public static PqrsSummaryResponse from(Pqrs pqrs) {
        return new PqrsSummaryResponse(pqrs.getId(), pqrs.getType(), pqrs.getSubject(),
                pqrs.getStatus(), pqrs.getCreatedAt());
    }
}
