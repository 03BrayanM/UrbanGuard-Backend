package co.edu.unicauca.community_service.messaging;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.community_service.service.CommunityEventOutboxPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Publica la creación confirmada de una solicitud de vinculación para los
 * administradores del conjunto. No incluye correo ni datos sensibles del
 * solicitante; solo la unidad solicitada para contexto rápido en el aviso.
 */
@Component
public class JoinRequestCreatedPublisher {

    static final String EVENT_TYPE = "requests.created";
    static final String ROUTING_KEY = EVENT_TYPE;
    static final String CHANNEL = "requests";
    static final String PRIORITY = "HIGH";

    private final CommunityEventOutboxPublisher outbox;
    private final ObjectMapper mapper;

    public JoinRequestCreatedPublisher(CommunityEventOutboxPublisher outbox, ObjectMapper mapper) {
        this.outbox = outbox;
        this.mapper = mapper;
    }

    public void publish(UUID complexId, UUID requestId, String unitLabel, Instant createdAt) {
        String safeUnit = unitLabel == null || unitLabel.isBlank() ? null : unitLabel.trim();
        String body = safeUnit == null
                ? "Hay una nueva solicitud de vinculación pendiente por revisar."
                : "Hay una nueva solicitud de vinculación para la unidad " + safeUnit + ".";
        Map<String, Object> payload = Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", EVENT_TYPE,
                "occurredAt", createdAt.toString(),
                "conjuntoId", complexId.toString(),
                "audience", Map.of("type", "ROLE", "role", "ADMIN"),
                "notification", Map.of(
                        "title", "Nueva solicitud de vinculación",
                        "body", body,
                        "channel", CHANNEL,
                        "priority", PRIORITY),
                "data", Map.of(
                        "deepLink", "urbanguard://requests/admin",
                        "requestId", requestId.toString()));
        outbox.enqueue(ROUTING_KEY, write(payload));
    }

    private String write(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo serializar el evento de creación de solicitud", ex);
        }
    }
}
