package co.edu.unicauca.community_service.messaging;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.service.CommunityEventOutboxPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Publica el cierre de una PQRS para que el residente autor se entere sin volver
 * a consultar la pantalla.
 *
 * <p>Alcance deliberadamente estrecho: solo {@link #NOTIFIABLE} (resuelta o
 * rechazada) genera evento. El paso por {@code IN_PROGRESS} y el avance
 * {@code IN_PROGRESS → IN_PROGRESS} no avisan, aunque lleven respuesta nueva.
 *
 * <p>La audiencia es el autor ({@code authorId}, el {@code public_id} de
 * identity-service) y el canal {@code pqrs} casa con el canal Android del mismo
 * nombre. El cuerpo se serializa a mano (sin conversores AMQP) siguiendo el
 * contrato de {@code notifications.queue}, igual que
 * {@link VisitorArrivalPublisher} y {@link JoinRequestDecisionPublisher}.
 *
 * <p>Los fallos de mensajería no se capturan aquí: el llamador decide (el cambio
 * de estado ya está persistido y el aviso es informativo).
 */
@Component
public class PqrsStatusChangedPublisher {

    static final String EVENT_TYPE = "community.pqrs.status_changed";
    static final String ROUTING_KEY = EVENT_TYPE;
    static final String CHANNEL = "pqrs";
    static final String PRIORITY = "HIGH";

    /** Destinos que avisan al residente: avance a revisión y cierre de la PQRS. */
    static final Set<PqrsStatus> NOTIFIABLE = Set.of(
            PqrsStatus.IN_PROGRESS,
            PqrsStatus.RESOLVED,
            PqrsStatus.REJECTED);

    /** El asunto de la PQRS admite 120 caracteres; el cuerpo del aviso no debe crecer tanto. */
    private static final int SUBJECT_MAX_LENGTH = 80;

    private final CommunityEventOutboxPublisher outbox;
    private final ObjectMapper mapper;

    public PqrsStatusChangedPublisher(CommunityEventOutboxPublisher outbox, ObjectMapper mapper) {
        this.outbox = outbox;
        this.mapper = mapper;
    }

    /**
     * Publica el evento de una transición ya confirmada. No hace nada si el
     * destino no es de cierre.
     *
     * @throws IllegalStateException si el payload no se puede serializar
     */
    public void publish(UUID complexId, UUID pqrsId, UUID authorId, Pqrs.Transition transition,
            String subject) {
        if (!NOTIFIABLE.contains(transition.to())) {
            return;
        }
        Map<String, Object> payload = Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", EVENT_TYPE,
                "occurredAt", transition.at().toString(),
                "conjuntoId", complexId.toString(),
                "audience", Map.of("type", "USER", "userIds", List.of(authorId.toString())),
                "notification", Map.of(
                        "title", title(transition),
                        "body", body(subject, transition.to()),
                        "channel", CHANNEL,
                        "priority", PRIORITY),
                "data", Map.of(
                        "deepLink", "urbanguard://pqrs/" + pqrsId,
                        "pqrsId", pqrsId.toString(),
                        "status", transition.to().name(),
                        "previousStatus", transition.from().name()));
        outbox.enqueue(ROUTING_KEY, write(payload));
    }

    private static String title(Pqrs.Transition transition) {
        return switch (transition.to()) {
            case RESOLVED -> "Tu PQRS fue resuelta";
            case REJECTED -> "Tu PQRS fue rechazada";
            case IN_PROGRESS -> transition.from() == PqrsStatus.IN_PROGRESS
                    ? "Nueva respuesta en tu PQRS"
                    : "Tu PQRS está en revisión";
            default -> "Actualización de tu PQRS";
        };
    }

    private static String body(String subject, PqrsStatus target) {
        String shown = subject == null || subject.isBlank() ? "Tu PQRS" : subject.trim();
        if (shown.length() > SUBJECT_MAX_LENGTH) {
            shown = shown.substring(0, SUBJECT_MAX_LENGTH - 1) + "…";
        }
        if (target == PqrsStatus.IN_PROGRESS) {
            return "\"" + shown + "\": la administración actualizó tu solicitud.";
        }
        return "\"" + shown + "\": ya puedes leer la respuesta de la administración.";
    }

    private String write(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo serializar el evento de cambio de estado de PQRS", ex);
        }
    }
}
