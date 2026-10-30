package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;

/**
 * Fila de la bandeja de PQRS recibidas que ve el administrador.
 *
 * <p>Es independiente de {@link CreatePqrsResponse} y de
 * {@link PqrsSummaryResponse} para no alterar los contratos existentes del
 * residente. Incluye la última respuesta administrativa para que el listado
 * muestre el estado de gestión sin abrir el detalle.
 */
public record PqrsAdminSummaryResponse(UUID id, PqrsType type, String subject, String description,
        PqrsStatus status, UUID authorId, String authorName, Instant createdAt, Instant updatedAt,
        String adminResponse, Instant respondedAt, Instant resolvedAt) {

    public static PqrsAdminSummaryResponse from(Pqrs pqrs, String authorName) {
        return new PqrsAdminSummaryResponse(pqrs.getId(), pqrs.getType(), pqrs.getSubject(),
                pqrs.getDescription(), pqrs.getStatus(), pqrs.getAuthorId(), authorName,
                pqrs.getCreatedAt(), updatedAt(pqrs), pqrs.getAdminResponse(),
                pqrs.getRespondedAt(), pqrs.getResolvedAt());
    }

    private static Instant updatedAt(Pqrs pqrs) {
        return pqrs.getUpdatedAt() != null ? pqrs.getUpdatedAt() : pqrs.getCreatedAt();
    }
}
