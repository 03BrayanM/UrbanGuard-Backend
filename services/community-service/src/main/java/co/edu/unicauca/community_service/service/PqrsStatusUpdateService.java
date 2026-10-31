package co.edu.unicauca.community_service.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.UpdatePqrsStatusRequest;
import co.edu.unicauca.community_service.dto.response.PqrsAdminDetailResponse;
import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.messaging.PqrsStatusChangedPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Caso de uso: un administrador cambia el estado de una PQRS y registra la
 * respuesta que lo justifica.
 *
 * <p>Cuando la transición cierra la PQRS (resuelta o rechazada) se avisa al
 * residente autor. La publicación ocurre después de que
 * {@link PqrsStatusUpdateTransaction} confirma, así que ningún rollback produce
 * una notificación falsa.
 */
@Service
public class PqrsStatusUpdateService {

    private static final Logger log = LoggerFactory.getLogger(PqrsStatusUpdateService.class);

    private final PqrsAdminAccess access;
    private final PqrsStatusUpdateTransaction transaction;
    private final PqrsAdminQueryService queries;
    private final PqrsStatusChangedPublisher publisher;
    private final Clock clock;

    public PqrsStatusUpdateService(PqrsAdminAccess access,
            PqrsStatusUpdateTransaction transaction, PqrsAdminQueryService queries,
            PqrsStatusChangedPublisher publisher, @Qualifier("pqrsClock") Clock clock) {
        this.access = access;
        this.transaction = transaction;
        this.queries = queries;
        this.publisher = publisher;
        this.clock = clock;
    }

    public PqrsAdminDetailResponse update(UUID complexId, UUID pqrsId,
            UpdatePqrsStatusRequest body, String bearer) {
        validate(body);
        UUID adminId = access.requireAdmin(complexId, bearer);
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        PqrsStatusUpdateTransaction.Result result = transaction.update(
                complexId, pqrsId, adminId, body.status(), body.response(), now);
        notifyAuthor(complexId, result);
        return queries.toDetail(result.pqrs(), result.history());
    }

    /**
     * Avisa al autor solo cuando la transición cierra la PQRS. Best-effort: un
     * fallo del broker no puede tumbar un cambio de estado ya persistido (mismo
     * criterio que las notificaciones de vinculación y de arribo de visitante).
     */
    private void notifyAuthor(UUID complexId, PqrsStatusUpdateTransaction.Result result) {
        Pqrs pqrs = result.pqrs();
        Pqrs.Transition transition = result.transition();
        if (pqrs.getAuthorId().equals(transition.respondedBy())) {
            // Un administrador que cierra su propia PQRS no se auto-notifica.
            return;
        }
        try {
            publisher.publish(complexId, pqrs.getId(), pqrs.getAuthorId(), transition, pqrs.getSubject());
        } catch (RuntimeException ex) {
            log.warn("No se pudo publicar el aviso de cambio de estado de la PQRS {}", pqrs.getId(), ex);
        }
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
