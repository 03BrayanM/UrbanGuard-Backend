package co.edu.unicauca.community_service.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.UpdatePqrsStatusRequest;
import co.edu.unicauca.community_service.dto.response.PqrsAdminDetailResponse;
import co.edu.unicauca.community_service.exception.ApiException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Caso de uso: un administrador cambia el estado de una PQRS y registra la
 * respuesta que lo justifica.
 *
 * <p>El aviso al residente se encola en el outbox dentro de la misma transacción
 * que el cambio de estado; si el broker falla, el evento queda pendiente para
 * reintento.
 */
@Service
public class PqrsStatusUpdateService {

    private final PqrsAdminAccess access;
    private final PqrsStatusUpdateTransaction transaction;
    private final PqrsAdminQueryService queries;
    private final Clock clock;

    public PqrsStatusUpdateService(PqrsAdminAccess access,
            PqrsStatusUpdateTransaction transaction, PqrsAdminQueryService queries,
            @Qualifier("pqrsClock") Clock clock) {
        this.access = access;
        this.transaction = transaction;
        this.queries = queries;
        this.clock = clock;
    }

    public PqrsAdminDetailResponse update(UUID complexId, UUID pqrsId,
            UpdatePqrsStatusRequest body, String bearer) {
        validate(body);
        UUID adminId = access.requireAdmin(complexId, bearer);
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        PqrsStatusUpdateTransaction.Result result = transaction.update(
                complexId, pqrsId, adminId, body.status(), body.response(), now);
        return queries.toDetail(result.pqrs(), result.history());
    }

    /**
     * Defensa en profundidad: el parser estricto ya valida el DTO, pero el
     * servicio también puede invocarse desde otros flujos.
     */
    private static void validate(UpdatePqrsStatusRequest body) {
        if (body.status() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El estado es obligatorio");
        }
        if (body.response() == null || body.response().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La respuesta es obligatoria");
        }
        if (body.response().length() > 2000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La respuesta supera 2000 caracteres");
        }
    }
}
