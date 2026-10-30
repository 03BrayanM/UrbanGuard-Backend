package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;

/**
 * Detalle administrativo de una PQRS con su historial completo de estados.
 *
 * <p>El historial se devuelve ordenado cronológicamente para que el
 * administrador pueda reconstruir la trazabilidad de la solicitud.
 */
public record PqrsAdminDetailResponse(UUID id, PqrsType type, String subject, String description,
        PqrsStatus status, UUID authorId, String authorName, Instant createdAt, Instant updatedAt,
        String adminResponse, UUID respondedBy, String respondedByName, Instant respondedAt,
        Instant resolvedAt, List<PqrsStatusHistoryResponse> history) {

    public static PqrsAdminDetailResponse from(Pqrs pqrs, String authorName,
            String respondedByName, List<PqrsStatusHistoryResponse> history) {
        return new PqrsAdminDetailResponse(pqrs.getId(), pqrs.getType(), pqrs.getSubject(),
                pqrs.getDescription(), pqrs.getStatus(), pqrs.getAuthorId(), authorName,
                pqrs.getCreatedAt(), updatedAt(pqrs), pqrs.getAdminResponse(),
                pqrs.getRespondedBy(), respondedByName, pqrs.getRespondedAt(),
                pqrs.getResolvedAt(), history);
    }

    private static Instant updatedAt(Pqrs pqrs) {
        return pqrs.getUpdatedAt() != null ? pqrs.getUpdatedAt() : pqrs.getCreatedAt();
    }
}
