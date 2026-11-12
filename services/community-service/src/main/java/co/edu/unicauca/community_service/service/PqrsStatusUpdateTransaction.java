package co.edu.unicauca.community_service.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsStatusHistory;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.messaging.PqrsStatusChangedPublisher;
import co.edu.unicauca.community_service.repository.PqrsRepository;
import co.edu.unicauca.community_service.repository.PqrsStatusHistoryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aplica el cambio de estado dentro de una transacción y deja el historial.
 *
 * <p>La fila se bloquea con {@code SELECT ... FOR UPDATE} para que dos
 * administradores no apliquen transiciones concurrentes sobre la misma PQRS.
 * La validación de la transición vive en la entidad (patrón State).
 */
@Service
public class PqrsStatusUpdateTransaction {

    private final PqrsRepository pqrs;
    private final PqrsStatusHistoryRepository history;
    private final PqrsStatusChangedPublisher publisher;

    public PqrsStatusUpdateTransaction(PqrsRepository pqrs, PqrsStatusHistoryRepository history,
            PqrsStatusChangedPublisher publisher) {
        this.pqrs = pqrs;
        this.history = history;
        this.publisher = publisher;
    }

    @Transactional
    public Result update(UUID complexId, UUID pqrsId, UUID adminId, PqrsStatus target,
            String response, Instant now) {
        Pqrs found = pqrs.findForUpdate(pqrsId, complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PQRS no encontrada"));
        Pqrs.Transition transition = found.transitionTo(target, response, adminId, now);
        history.saveAndFlush(PqrsStatusHistory.from(found.getId(), transition));
        if (!found.getAuthorId().equals(adminId)) {
            publisher.publish(complexId, found.getId(), found.getAuthorId(), transition, found.getSubject());
        }
        List<PqrsStatusHistory> entries = history.findByPqrsIdOrderByCreatedAtAscIdAsc(found.getId());
        return new Result(found, entries, transition);
    }

    /**
     * Resultado de la transacción: PQRS actualizada, su historial completo y la
     * transición aplicada (de donde el aviso toma {@code from}, {@code to} y la
     * marca de tiempo).
     */
    public record Result(Pqrs pqrs, List<PqrsStatusHistory> history, Pqrs.Transition transition) {
    }
}
