package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsStatusHistory;

/** Una actualización administrativa visible al residente propietario. */
public record PqrsResidentHistoryResponse(UUID id, PqrsStatus fromStatus,
        PqrsStatus toStatus, String response, Instant createdAt) {

    public static PqrsResidentHistoryResponse from(PqrsStatusHistory entry) {
        return new PqrsResidentHistoryResponse(entry.getId(), entry.getFromStatus(),
                entry.getToStatus(), entry.getResponse(), entry.getCreatedAt());
    }
}
