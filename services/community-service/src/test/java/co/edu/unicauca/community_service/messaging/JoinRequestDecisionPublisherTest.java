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
 * El evento que recibe el solicitante cuando el administrador resuelve su
 * solicitud: routing key, audiencia y cuerpo según el contrato de
 * {@code notifications.queue}. El mapper se sustituye por un doble para poder
 * inspeccionar el payload y forzar el fallo de serialización.
 */
@ExtendWith(MockitoExtension.class)
class JoinRequestDecisionPublisherTest {

    private static final String EXCHANGE = "urbanguard.events";
    private static final String SERIALIZED = "{\"eventType\":\"requests.approved\"}";
    private static final String COMPLEX_NAME = "Comuneros";
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID REQUEST = UUID.randomUUID();
    private static final UUID APPLICANT = UUID.randomUUID();

    @Mock RabbitTemplate rabbit;
    @Mock ObjectMapper mapper;

    private JoinRequestDecisionPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new JoinRequestDecisionPublisher(rabbit, new RabbitProperties(EXCHANGE), mapper);
    }

    @Test
    void approvedPublishesTheContractEventForTheApplicant() {
        givenSerializationWorks();

        publisher.publishApproved(COMPLEX, REQUEST, APPLICANT, COMPLEX_NAME);

        Map<String, Object> payload = capturedPayload();
        assertThat(payload.get("eventType")).isEqualTo("requests.approved");
        assertThat(payload.get("conjuntoId")).isEqualTo(COMPLEX.toString());
        assertThat(payload.get("audience"))
                .isEqualTo(Map.of("type", "USER", "userIds", List.of(APPLICANT.toString())));
        assertThat(UUID.fromString((String) payload.get("eventId"))).isNotNull();
        assertThat(payload.get("occurredAt")).isNotNull();

        Map<String, Object> notification = notificationOf(payload);
        assertThat(notification.get("title")).isEqualTo("Solicitud aprobada");
        assertThat(notification.get("body")).isEqualTo("Tu vinculación a " + COMPLEX_NAME + " fue aprobada");
        assertThat(notification.get("channel")).isEqualTo("requests");
        assertThat(notification.get("priority")).isEqualTo("HIGH");

        Map<String, Object> data = (Map<String, Object>) payload.get("data");
        assertThat(data.get("deepLink")).isEqualTo("urbanguard://requests/" + REQUEST);
        assertThat(data.get("requestId")).isEqualTo(REQUEST.toString());
        assertThat(data.get("status")).isEqualTo("APPROVED");

        verify(rabbit).convertAndSend(EXCHANGE, "requests.approved", SERIALIZED);
    }

    @Test
    void rejectedIncludesTheReasonInTheBody() {
        givenSerializationWorks();

        publisher.publishRejected(COMPLEX, REQUEST, APPLICANT, COMPLEX_NAME, "La unidad no coincide");

        Map<String, Object> payload = capturedPayload();
        assertThat(payload.get("eventType")).isEqualTo("requests.rejected");
        assertThat(notificationOf(payload).get("title")).isEqualTo("Solicitud rechazada");
        assertThat(bodyOf(payload))
                .isEqualTo("Tu vinculación a " + COMPLEX_NAME + " fue rechazada: La unidad no coincide");
        assertThat(((Map<String, Object>) payload.get("data")).get("status")).isEqualTo("REJECTED");

        verify(rabbit).convertAndSend(EXCHANGE, "requests.rejected", SERIALIZED);
    }

    @Test
    void rejectedWithoutReasonOmitsTheSuffix() {
        givenSerializationWorks();

        publisher.publishRejected(COMPLEX, REQUEST, APPLICANT, COMPLEX_NAME, null);

        assertThat(bodyOf(capturedPayload()))
                .isEqualTo("Tu vinculación a " + COMPLEX_NAME + " fue rechazada");
    }

    @Test
    void rejectedWithBlankReasonOmitsTheSuffix() {
        givenSerializationWorks();

        publisher.publishRejected(COMPLEX, REQUEST, APPLICANT, COMPLEX_NAME, "   ");

        assertThat(bodyOf(capturedPayload()))
                .isEqualTo("Tu vinculación a " + COMPLEX_NAME + " fue rechazada");
    }

    @Test
    void missingComplexNameFallsBackToAGenericLabel() {
        givenSerializationWorks();

        publisher.publishApproved(COMPLEX, REQUEST, APPLICANT, null);

        assertThat(bodyOf(capturedPayload())).isEqualTo("Tu vinculación a el conjunto fue aprobada");
    }

    @Test
    void blankComplexNameFallsBackToAGenericLabel() {
        givenSerializationWorks();

        publisher.publishApproved(COMPLEX, REQUEST, APPLICANT, "   ");

        assertThat(bodyOf(capturedPayload())).isEqualTo("Tu vinculación a el conjunto fue aprobada");
    }

    @Test
    void serializationFailureIsReportedAndNothingIsPublished() {
        when(mapper.writeValueAsString(any())).thenThrow(new IllegalStateException("mapper roto"));

        assertThatThrownBy(() -> publisher.publishApproved(COMPLEX, REQUEST, APPLICANT, COMPLEX_NAME))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No se pudo serializar el evento de decisión de vinculación");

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
