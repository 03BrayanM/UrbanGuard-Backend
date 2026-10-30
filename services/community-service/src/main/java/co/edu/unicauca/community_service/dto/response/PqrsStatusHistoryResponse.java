package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsStatusHistory;

/** Una transición del historial de una PQRS. */
public record PqrsStatusHistoryResponse(UUID id, PqrsStatus fromStatus, PqrsStatus toStatus,
        String response, UUID respondedBy, String respondedByName, Instant createdAt) {

    public static PqrsStatusHistoryResponse from(PqrsStatusHistory entry, String respondedByName) {
        return new PqrsStatusHistoryResponse(entry.getId(), entry.getFromStatus(),
                entry.getToStatus(), entry.getResponse(), entry.getRespondedBy(),
                respondedByName, entry.getCreatedAt());
    }
}
