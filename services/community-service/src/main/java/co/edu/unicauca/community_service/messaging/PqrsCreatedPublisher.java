package co.edu.unicauca.community_service.messaging;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.community_service.config.RabbitProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Publica la creación confirmada de una PQRS para los administradores del
 * conjunto. El evento no incluye el detalle de la solicitud, que se consulta
 * desde la pantalla autenticada.
 */
@Component
public class PqrsCreatedPublisher {

    static final String EVENT_TYPE = "community.pqrs.created";
    static final String ROUTING_KEY = EVENT_TYPE;
    static final String CHANNEL = "pqrs";

    private final RabbitTemplate rabbit;
    private final RabbitProperties props;
    private final ObjectMapper mapper;

    public PqrsCreatedPublisher(RabbitTemplate rabbit, RabbitProperties props, ObjectMapper mapper) {
        this.rabbit = rabbit;
        this.props = props;
        this.mapper = mapper;
    }

    public void publish(UUID complexId, UUID pqrsId, Instant createdAt) {
        Map<String, Object> payload = Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", EVENT_TYPE,
                "occurredAt", createdAt.toString(),
                "conjuntoId", complexId.toString(),
                "audience", Map.of("type", "ROLE", "role", "ADMIN"),
                "notification", Map.of(
                        "title", "Nueva PQRS recibida",
                        "body", "Hay una nueva solicitud por revisar.",
                        "channel", CHANNEL,
                        "priority", "HIGH"),
                "data", Map.of(
                        "deepLink", "urbanguard://pqrs/admin/" + pqrsId,
                        "pqrsId", pqrsId.toString()));
        rabbit.convertAndSend(props.exchange(), ROUTING_KEY, write(payload));
    }

    private String write(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo serializar el evento de creación de PQRS", ex);
        }
    }
}
