package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Estado de una PQRS implementado con el patrón State.
 *
 * <p>Cada estado conoce los estados a los que puede transitar y el efecto que
 * produce al entrar. La entidad {@link Pqrs} actúa como contexto: delega en este
 * contrato la validación y deja en {@code Pqrs.transitionTo(...)} la escritura de
 * los campos comunes (respuesta, responsable y marcas de tiempo).
 *
 * <p>El flujo de creación no usa este contrato: una PQRS nueva siempre nace en
 * {@link PqrsStatus#SUBMITTED} desde el constructor, exactamente como antes.
 *
 * <p>Estados terminales: {@link PqrsStatus#RESOLVED}, {@link PqrsStatus#REJECTED}
 * y {@link PqrsStatus#CLOSED}. Reabrir una PQRS cerrada queda fuera del alcance
 * de esta iteración.
 */
public sealed interface PqrsState {

    /** Estados que un administrador puede fijar manualmente. */
    Set<PqrsStatus> ADMIN_TARGETS = Collections.unmodifiableSet(
            EnumSet.of(PqrsStatus.IN_PROGRESS, PqrsStatus.RESOLVED, PqrsStatus.REJECTED));

    /** Estados alcanzables desde un estado abierto. */
    Set<PqrsStatus> OPEN_TARGETS = ADMIN_TARGETS;

    /**
     * Estados alcanzables desde {@link PqrsStatus#IN_PROGRESS}: además de los
     * destinos de administrador, el propio estado se permite para registrar
     * avances sin cerrar la PQRS.
     */
    Set<PqrsStatus> IN_PROGRESS_TARGETS = Collections.unmodifiableSet(
            EnumSet.of(PqrsStatus.IN_PROGRESS, PqrsStatus.RESOLVED, PqrsStatus.REJECTED));

    /** Estado persistido que representa esta instancia. */
    PqrsStatus status();

    /** Estados a los que se puede transitar desde este estado. */
    Set<PqrsStatus> allowedTargets();

    /** Efecto colateral de entrar al estado. */
    void onEnter(Pqrs pqrs, Instant at);

    /** Indica si el destino es alcanzable desde este estado. */
    default boolean canTransitionTo(PqrsStatus target) {
        return target != null && allowedTargets().contains(target);
    }

    /** Resuelve el estado correspondiente a un valor persistido. */
    static PqrsState of(PqrsStatus status) {
        Objects.requireNonNull(status, "status");
        return switch (status) {
            case SUBMITTED -> Submitted.INSTANCE;
            case IN_REVIEW -> InReview.INSTANCE;
            case IN_PROGRESS -> InProgress.INSTANCE;
            case RESOLVED -> Resolved.INSTANCE;
            case REJECTED -> Rejected.INSTANCE;
            case CLOSED -> Closed.INSTANCE;
        };
    }

    /** PQRS recién creada: aún no la toma un administrador. */
    record Submitted() implements PqrsState {
        static final Submitted INSTANCE = new Submitted();

        @Override
        public PqrsStatus status() {
            return PqrsStatus.SUBMITTED;
        }

        @Override
        public Set<PqrsStatus> allowedTargets() {
            return OPEN_TARGETS;
        }

        @Override
        public void onEnter(Pqrs pqrs, Instant at) {
            // Sin efectos adicionales.
        }
    }

    /** PQRS en revisión por la administración. */
    record InReview() implements PqrsState {
        static final InReview INSTANCE = new InReview();

        @Override
        public PqrsStatus status() {
            return PqrsStatus.IN_REVIEW;
        }

        @Override
        public Set<PqrsStatus> allowedTargets() {
            return OPEN_TARGETS;
        }

        @Override
        public void onEnter(Pqrs pqrs, Instant at) {
            // Sin efectos adicionales.
        }
    }

    /** PQRS atendida parcialmente; admite avances sin cerrarla. */
    record InProgress() implements PqrsState {
        static final InProgress INSTANCE = new InProgress();

        @Override
        public PqrsStatus status() {
            return PqrsStatus.IN_PROGRESS;
        }

        @Override
        public Set<PqrsStatus> allowedTargets() {
            return IN_PROGRESS_TARGETS;
        }

        @Override
        public void onEnter(Pqrs pqrs, Instant at) {
            // Sin efectos adicionales.
        }
    }

    /** PQRS resuelta: estado terminal y única transición que fija resolvedAt. */
    record Resolved() implements PqrsState {
        static final Resolved INSTANCE = new Resolved();

        @Override
        public PqrsStatus status() {
            return PqrsStatus.RESOLVED;
        }

        @Override
        public Set<PqrsStatus> allowedTargets() {
            return Set.of();
        }

        @Override
        public void onEnter(Pqrs pqrs, Instant at) {
            pqrs.markResolved(at);
        }
    }

    /** PQRS rechazada: estado terminal. */
    record Rejected() implements PqrsState {
        static final Rejected INSTANCE = new Rejected();

        @Override
        public PqrsStatus status() {
            return PqrsStatus.REJECTED;
        }

        @Override
        public Set<PqrsStatus> allowedTargets() {
            return Set.of();
        }

        @Override
        public void onEnter(Pqrs pqrs, Instant at) {
            // Sin efectos adicionales.
        }
    }

    /** PQRS cerrada: estado terminal heredado, no se reabre. */
    record Closed() implements PqrsState {
        static final Closed INSTANCE = new Closed();

        @Override
        public PqrsStatus status() {
            return PqrsStatus.CLOSED;
        }

        @Override
        public Set<PqrsStatus> allowedTargets() {
            return Set.of();
        }

        @Override
        public void onEnter(Pqrs pqrs, Instant at) {
            // Sin efectos adicionales.
        }
    }
}
