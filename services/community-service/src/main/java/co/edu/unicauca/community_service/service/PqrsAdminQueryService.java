package co.edu.unicauca.community_service.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.response.PqrsAdminDetailResponse;
import co.edu.unicauca.community_service.dto.response.PqrsAdminSummaryResponse;
import co.edu.unicauca.community_service.dto.response.PqrsStatusHistoryResponse;
import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsStatusHistory;
import co.edu.unicauca.community_service.entity.PqrsType;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.PqrsRepository;
import co.edu.unicauca.community_service.repository.PqrsStatusHistoryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consultas de la bandeja administrativa de PQRS.
 *
 * <p>No reutiliza {@link PqrsQueryService} porque aquel está acotado al
 * residente dueño de la solicitud y devuelve el contrato de creación. Este
 * servicio exige rol ADMIN en el conjunto y devuelve la vista de gestión.
 */
@Service
public class PqrsAdminQueryService {

    private final PqrsAdminAccess access;
    private final PqrsParticipantNames names;
    private final PqrsRepository pqrs;
    private final PqrsStatusHistoryRepository history;

    public PqrsAdminQueryService(PqrsAdminAccess access, PqrsParticipantNames names,
            PqrsRepository pqrs, PqrsStatusHistoryRepository history) {
        this.access = access;
        this.names = names;
        this.pqrs = pqrs;
        this.history = history;
    }

    @Transactional(readOnly = true)
    public List<PqrsAdminSummaryResponse> list(UUID complexId, String statusParam,
            String typeParam, String bearer) {
        access.requireAdmin(complexId, bearer);
        PqrsStatus status = parseFilter(PqrsStatus.class, statusParam);
        PqrsType type = parseFilter(PqrsType.class, typeParam);
        List<Pqrs> matches = pqrs.findForAdmin(complexId, status, type);
        Map<UUID, String> authorNames = new HashMap<>();
        return matches.stream()
                .map(row -> PqrsAdminSummaryResponse.from(row,
                        authorNames.computeIfAbsent(row.getAuthorId(), names::authorName)))
                .toList();
    }

    @Transactional(readOnly = true)
    public PqrsAdminDetailResponse detail(UUID complexId, UUID pqrsId, String bearer) {
        access.requireAdmin(complexId, bearer);
        Pqrs found = pqrs.findByIdAndComplex_Id(pqrsId, complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PQRS no encontrada"));
        return toDetail(found, history.findByPqrsIdOrderByCreatedAtAscIdAsc(found.getId()));
    }

    /**
     * Mapea una PQRS y su historial al contrato administrativo. Se expone para
     * que el cambio de estado reutilice exactamente la misma representación.
     */
    public PqrsAdminDetailResponse toDetail(Pqrs pqrs, List<PqrsStatusHistory> entries) {
        Map<UUID, String> responderNames = new HashMap<>();
        List<PqrsStatusHistoryResponse> historyResponses = entries.stream()
                .map(entry -> PqrsStatusHistoryResponse.from(entry,
                        responderNames.computeIfAbsent(entry.getRespondedBy(), names::responderName)))
                .toList();
        String respondedByName = pqrs.getRespondedBy() == null ? null
                : responderNames.computeIfAbsent(pqrs.getRespondedBy(), names::responderName);
        return PqrsAdminDetailResponse.from(pqrs, names.authorName(pqrs.getAuthorId()),
                respondedByName, historyResponses);
    }

    private static <T extends Enum<T>> T parseFilter(Class<T> type, String value) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Filtro de PQRS inválido");
        }
    }
}
