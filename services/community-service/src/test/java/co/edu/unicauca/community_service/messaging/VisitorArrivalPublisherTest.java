package co.edu.unicauca.community_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.community_service.config.RabbitProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Cuerpo del evento de arribo según el contrato de {@code notifications.queue},
 * incluidos los casos límite del nombre del visitante y del número de
 * acompañantes. El mapper se sustituye por un doble para inspeccionar el payload
 * y forzar el fallo de serialización.
 *
 * <p>Nota: los ficheros {@code *IT} no entran en los includes por defecto de
 * surefire y community-service no configura failsafe, así que
 * {@code VisitorArrivalPublisherIT} no llega a ejecutarse; esta cobertura se
 * aporta aquí.
 */
@ExtendWith(MockitoExtension.class)
class VisitorArrivalPublisherTest {

    private static final String EXCHANGE = "urbanguard.events";
    private static final String SERIALIZED = "{\"eventType\":\"security.visitor.arrived\"}";
    private static final String GENERIC_BODY = "Tu visitante ha ingresado al conjunto";
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID INVITATION = UUID.randomUUID();
    private static final UUID CREATOR = UUID.randomUUID();

    @Mock RabbitTemplate rabbit;
    @Mock ObjectMapper mapper;

    private VisitorArrivalPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new VisitorArrivalPublisher(rabbit, new RabbitProperties(EXCHANGE), mapper);
    }

    @Test
    void namedVisitorWithCompanionsPublishesTheContractEvent() {
        givenSerializationWorks();

        publisher.publishArrival(COMPLEX, INVITATION, CREATOR, "Ana", 3);

        Map<String, Object> payload = capturedPayload();
        assertThat(payload.get("eventType")).isEqualTo("security.visitor.arrived");
        assertThat(payload.get("conjuntoId")).isEqualTo(COMPLEX.toString());
        assertThat(payload.get("audience"))
                .isEqualTo(Map.of("type", "USER", "userIds", List.of(CREATOR.toString())));

        Map<String, Object> notification = notificationOf(payload);
        assertThat(notification.get("title")).isEqualTo("Visitante autorizado");
        assertThat(notification.get("body")).isEqualTo("Ana ha ingresado al conjunto con 2 acompañantes");
        assertThat(notification.get("channel")).isEqualTo("visitors");
        assertThat(notification.get("priority")).isEqualTo("HIGH");
        assertThat(((Map<String, Object>) payload.get("data")).get("deepLink"))
                .isEqualTo("urbanguard://visitors/" + INVITATION);

        verify(rabbit).convertAndSend(EXCHANGE, "security.visitor.arrived", SERIALIZED);
    }

    @Test
    void singleGuestOmitsTheCompanionsSuffix() {
        givenSerializationWorks();

        publisher.publishArrival(COMPLEX, INVITATION, CREATOR, "Luis", 1);

        assertThat(bodyOf(capturedPayload())).isEqualTo("Luis ha ingresado al conjunto");
    }

    @Test
    void missingGuestCountOmitsTheCompanionsSuffix() {
        givenSerializationWorks();

        publisher.publishArrival(COMPLEX, INVITATION, CREATOR, "Luis", null);

        assertThat(bodyOf(capturedPayload())).isEqualTo("Luis ha ingresado al conjunto");
    }

    @Test
    void missingVisitorNameUsesTheGenericBody() {
        givenSerializationWorks();

        publisher.publishArrival(COMPLEX, INVITATION, CREATOR, null, null);

        assertThat(bodyOf(capturedPayload())).isEqualTo(GENERIC_BODY);
    }

    @Test
    void blankVisitorNameUsesTheGenericBody() {
        givenSerializationWorks();

        publisher.publishArrival(COMPLEX, INVITATION, CREATOR, "   ", 2);

        assertThat(bodyOf(capturedPayload()))
                .isEqualTo(GENERIC_BODY + " con 1 acompañantes");
    }

    @Test
    void serializationFailureIsReportedAndNothingIsPublished() {
        when(mapper.writeValueAsString(any())).thenThrow(new IllegalStateException("mapper roto"));

        assertThatThrownBy(() -> publisher.publishArrival(COMPLEX, INVITATION, CREATOR, "Ana", 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No se pudo serializar el evento de arribo");

        verify(rabbit, never()).convertAndSend(any(String.class), any(String.class), any(Object.class));
    }

    private void givenSerializationWorks() {
        when(mapper.writeValueAsString(any())).thenReturn(SERIALIZED);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturedPayload() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(mapper).writeValueAsString(captor.capture());
        return (Map<String, Object>) captor.getValue();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> notificationOf(Map<String, Object> payload) {
        return (Map<String, Object>) payload.get("notification");
    }

    private static Object bodyOf(Map<String, Object> payload) {
        return notificationOf(payload).get("body");
    }
}
