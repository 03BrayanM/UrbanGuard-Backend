package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;

public record CreatePqrsResponse(UUID id, PqrsType type, String subject, String description,
        PqrsStatus status, Instant createdAt) {
    public static CreatePqrsResponse from(Pqrs pqrs) {
        return new CreatePqrsResponse(pqrs.getId(), pqrs.getType(), pqrs.getSubject(),
                pqrs.getDescription(), pqrs.getStatus(), pqrs.getCreatedAt());
    }
}
