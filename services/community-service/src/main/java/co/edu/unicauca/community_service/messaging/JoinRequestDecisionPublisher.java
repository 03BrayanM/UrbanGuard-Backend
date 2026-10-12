package co.edu.unicauca.community_service.messaging;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.community_service.config.RabbitProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Publica la decisión del administrador sobre una solicitud de vinculación.
 *
 * <p>La audiencia es el solicitante ({@code public_id} de identity-service, no
 * el {@code sub}): mientras su solicitud siga pendiente puede tener un token
 * provisional en ese conjunto, y es el único evento que debe recibir. El canal
 * {@code requests} y el {@code deepLink} coinciden con los que espera la app.
 *
 * <p>El cuerpo se serializa a mano (sin conversores AMQP) siguiendo el contrato
 * de {@code notifications.queue}, igual que {@link VisitorArrivalPublisher}.
 */
@Component
public class JoinRequestDecisionPublisher {

    static final String APPROVED_EVENT_TYPE = "requests.approved";
    static final String REJECTED_EVENT_TYPE = "requests.rejected";
    static final String CHANNEL = "requests";

    private final RabbitTemplate rabbit;
    private final RabbitProperties props;
    private final ObjectMapper mapper;

    public JoinRequestDecisionPublisher(RabbitTemplate rabbit, RabbitProperties props, ObjectMapper mapper) {
        this.rabbit = rabbit;
        this.props = props;
        this.mapper = mapper;
    }

    public void publishApproved(UUID complexId, UUID requestId, UUID applicantUserId, String complexName) {
        publish(APPROVED_EVENT_TYPE, complexId, requestId, applicantUserId,
                "Solicitud aprobada",
                "Tu vinculación a " + name(complexName) + " fue aprobada");
    }

    public void publishRejected(UUID complexId, UUID requestId, UUID applicantUserId, String complexName,
            String reason) {
        publish(REJECTED_EVENT_TYPE, complexId, requestId, applicantUserId,
                "Solicitud rechazada",
                "Tu vinculación a " + name(complexName) + " fue rechazada" + detail(reason));
    }

    private void publish(String eventType, UUID complexId, UUID requestId, UUID applicantUserId,
            String title, String body) {
        Map<String, Object> payload = Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", eventType,
                "occurredAt", Instant.now().toString(),
                "conjuntoId", complexId.toString(),
                "audience", Map.of("type", "USER", "userIds", List.of(applicantUserId.toString())),
                "notification", Map.of(
                        "title", title,
                        "body", body,
                        "channel", CHANNEL,
                        "priority", "HIGH"),
                "data", Map.of(
                        "deepLink", "urbanguard://requests/" + requestId,
                        "requestId", requestId.toString(),
                        "status", eventType.substring(eventType.indexOf('.') + 1).toUpperCase(java.util.Locale.ROOT)));
        rabbit.convertAndSend(props.exchange(), eventType, write(payload));
    }

    private String name(String complexName) {
        return complexName == null || complexName.isBlank() ? "el conjunto" : complexName;
    }

    private String detail(String reason) {
        return reason == null || reason.isBlank() ? "" : ": " + reason.trim();
    }

    private String write(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo serializar el evento de decisión de vinculación", ex);
        }
    }
}
