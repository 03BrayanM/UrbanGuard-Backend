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
 * Publica el arribo de un visitante tras una validación exitosa. El cuerpo se
 * serializa a mano (sin conversores AMQP) siguiendo el contrato de
 * {@code notifications.queue}: la audiencia es el creador de la invitación
 * ({@code public_id} de identity-service) y el canal es {@code visitors}.
 */
@Component
public class VisitorArrivalPublisher {

    static final String EVENT_TYPE = "security.visitor.arrived";
    static final String ROUTING_KEY = "security.visitor.arrived";
    static final String CHANNEL = "visitors";

    private final RabbitTemplate rabbit;
    private final RabbitProperties props;
    private final ObjectMapper mapper;

    public VisitorArrivalPublisher(RabbitTemplate rabbit, RabbitProperties props, ObjectMapper mapper) {
        this.rabbit = rabbit;
        this.props = props;
        this.mapper = mapper;
    }

    public void publishArrival(UUID complexId, UUID invitationId, UUID creatorUserId,
            String visitorName, Integer guestCount) {
        String body = visitorName == null || visitorName.isBlank()
                ? "Tu visitante ha ingresado al conjunto"
                : visitorName + " ha ingresado al conjunto";
        Map<String, Object> payload = Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", EVENT_TYPE,
                "occurredAt", Instant.now().toString(),
                "conjuntoId", complexId.toString(),
                "audience", Map.of("type", "USER", "userIds", List.of(creatorUserId.toString())),
                "notification", Map.of(
                        "title", "Visitante autorizado",
                        "body", body + companions(guestCount),
                        "channel", CHANNEL,
                        "priority", "HIGH"),
                "data", Map.of("deepLink", "urbanguard://visitors/" + invitationId));
        rabbit.convertAndSend(props.exchange(), ROUTING_KEY, write(payload));
    }

    private String companions(Integer guestCount) {
        if (guestCount != null && guestCount > 1) {
            return " con " + (guestCount - 1) + " acompañantes";
        }
        return "";
    }

    private String write(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo serializar el evento de arribo", ex);
        }
    }
}
