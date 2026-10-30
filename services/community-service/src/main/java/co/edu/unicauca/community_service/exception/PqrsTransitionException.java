package co.edu.unicauca.community_service.exception;

import co.edu.unicauca.community_service.entity.PqrsStatus;

/**
 * Transición de estado de PQRS no permitida por la máquina de estados.
 *
 * <p>Se traduce a HTTP 409 porque la petición es sintácticamente válida pero el
 * recurso ya no admite ese cambio: por ejemplo, reabrir una PQRS resuelta o
 * intentar pasar de {@code SUBMITTED} a {@code CLOSED}.
 */
public class PqrsTransitionException extends RuntimeException {

    private final PqrsStatus from;
    private final PqrsStatus to;

    public PqrsTransitionException(PqrsStatus from, PqrsStatus to) {
        super("No se puede cambiar una PQRS de " + from + " a " + to);
        this.from = from;
        this.to = to;
    }

    public PqrsStatus getFrom() {
        return from;
    }

    public PqrsStatus getTo() {
        return to;
    }
}
