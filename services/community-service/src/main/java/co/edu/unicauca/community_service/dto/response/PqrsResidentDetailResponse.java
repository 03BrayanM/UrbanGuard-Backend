package co.edu.unicauca.community_service.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsStatusHistory;
import co.edu.unicauca.community_service.entity.PqrsType;

/** Detalle propio con historial, sin datos internos de administración. */
public record PqrsResidentDetailResponse(UUID id, PqrsType type, String subject,
        String description, PqrsStatus status, Instant createdAt,
        List<PqrsResidentHistoryResponse> history) {

    public static PqrsResidentDetailResponse from(Pqrs pqrs, List<PqrsStatusHistory> entries) {
        return new PqrsResidentDetailResponse(pqrs.getId(), pqrs.getType(),
                pqrs.getSubject(), pqrs.getDescription(), pqrs.getStatus(), pqrs.getCreatedAt(),
                entries.stream().map(PqrsResidentHistoryResponse::from).toList());
    }
}
