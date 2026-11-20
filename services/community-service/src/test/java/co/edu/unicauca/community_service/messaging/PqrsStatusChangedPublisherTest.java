package co.edu.unicauca.community_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.service.CommunityEventOutboxPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

/**
 * El aviso que recibe el residente cuando su PQRS se cierra: routing key,
 * audiencia, cuerpo y el alcance (solo resuelta o rechazada). El mapper se
 * sustituye por un doble para inspeccionar el payload y forzar el fallo de
 * serialización.
 */
@ExtendWith(MockitoExtension.class)
class PqrsStatusChangedPublisherTest {

    private static final String SERIALIZED = "{\"eventType\":\"community.pqrs.status_changed\"}";
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID PQRS_ID = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final UUID ADMIN = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-30T18:00:00Z");
    private static final String SUBJECT = "Fuga de agua en el pasillo";

    @Mock CommunityEventOutboxPublisher outbox;
    @Mock ObjectMapper mapper;

    private PqrsStatusChangedPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new PqrsStatusChangedPublisher(outbox, mapper);
    }

    @Test
    void resolvedPublishesTheContractEventForTheAuthor() {
        givenSerializationWorks();

        publisher.publish(COMPLEX, PQRS_ID, AUTHOR, transition(PqrsStatus.SUBMITTED, PqrsStatus.RESOLVED),
                SUBJECT);

        Map<String, Object> payload = capturedPayload();
        assertThat(payload.get("eventType")).isEqualTo("community.pqrs.status_changed");
        assertThat(payload.get("conjuntoId")).isEqualTo(COMPLEX.toString());
        assertThat(payload.get("occurredAt")).isEqualTo(NOW.toString());
        assertThat(UUID.fromString((String) payload.get("eventId"))).isNotNull();
        assertThat(payload.get("audience"))
                .isEqualTo(Map.of("type", "USER", "userIds", List.of(AUTHOR.toString())));

        Map<String, Object> notification = notificationOf(payload);
        assertThat(notification.get("title")).isEqualTo("Tu PQRS fue resuelta");
        assertThat(notification.get("body"))
                .isEqualTo("\"" + SUBJECT + "\": ya puedes leer la respuesta de la administración.");
        assertThat(notification.get("channel")).isEqualTo("pqrs");
        assertThat(notification.get("priority")).isEqualTo("HIGH");

        Map<String, Object> data = dataOf(payload);
        assertThat(data.get("deepLink")).isEqualTo("urbanguard://pqrs/" + PQRS_ID);
        assertThat(data.get("pqrsId")).isEqualTo(PQRS_ID.toString());
        assertThat(data.get("status")).isEqualTo("RESOLVED");
        assertThat(data.get("previousStatus")).isEqualTo("SUBMITTED");

        verify(outbox).enqueue("community.pqrs.status_changed", SERIALIZED);
    }

    @Test
    void rejectedUsesItsOwnTitleAndKeepsThePreviousStatus() {
        givenSerializationWorks();

        publisher.publish(COMPLEX, PQRS_ID, AUTHOR,
                transition(PqrsStatus.IN_PROGRESS, PqrsStatus.REJECTED), SUBJECT);

        Map<String, Object> payload = capturedPayload();
        assertThat(notificationOf(payload).get("title")).isEqualTo("Tu PQRS fue rechazada");
        assertThat(dataOf(payload).get("status")).isEqualTo("REJECTED");
        assertThat(dataOf(payload).get("previousStatus")).isEqualTo("IN_PROGRESS");
    }

    @Test
    void inProgressFromSubmittedNotifiesTheAuthor() {
        givenSerializationWorks();

        publisher.publish(COMPLEX, PQRS_ID, AUTHOR, transition(PqrsStatus.SUBMITTED, PqrsStatus.IN_PROGRESS),
                SUBJECT);

        Map<String, Object> payload = capturedPayload();
        assertThat(notificationOf(payload).get("title")).isEqualTo("Tu PQRS está en revisión");
        assertThat(notificationOf(payload).get("body"))
                .isEqualTo("\"" + SUBJECT + "\": la administración actualizó tu solicitud.");
        assertThat(notificationOf(payload).get("priority")).isEqualTo("HIGH");
        assertThat(dataOf(payload).get("status")).isEqualTo("IN_PROGRESS");
        verify(outbox).enqueue("community.pqrs.status_changed", SERIALIZED);
    }

    @Test
    void repeatingInProgressNotifiesNewResponse() {
        givenSerializationWorks();

        publisher.publish(COMPLEX, PQRS_ID, AUTHOR,
                transition(PqrsStatus.IN_PROGRESS, PqrsStatus.IN_PROGRESS), SUBJECT);

        Map<String, Object> payload = capturedPayload();
        assertThat(notificationOf(payload).get("title")).isEqualTo("Nueva respuesta en tu PQRS");
        assertThat(dataOf(payload).get("previousStatus")).isEqualTo("IN_PROGRESS");
        verify(outbox).enqueue("community.pqrs.status_changed", SERIALIZED);
    }

    @Test
    void submittedTargetDoesNotPublishAnything() {
        publisher.publish(COMPLEX, PQRS_ID, AUTHOR,
                transition(PqrsStatus.SUBMITTED, PqrsStatus.SUBMITTED), SUBJECT);

        verifyNoInteractions(outbox, mapper);
    }

    @Test
    void longSubjectIsTruncatedInTheBody() {
        givenSerializationWorks();
        String subject = "Un asunto larguísimo que no cabe en el cuerpo del aviso de la PQRS y sigue creciendo";

        publisher.publish(COMPLEX, PQRS_ID, AUTHOR, transition(PqrsStatus.SUBMITTED, PqrsStatus.RESOLVED),
                subject);

        String body = (String) notificationOf(capturedPayload()).get("body");
        assertThat(body).startsWith("\"Un asunto larguísimo").endsWith("…\": ya puedes leer la respuesta de "
                + "la administración.");
        assertThat(body.length()).isLessThan(subject.length() + 60);
    }

    @Test
    void blankSubjectFallsBackToAGenericLabel() {
        givenSerializationWorks();

        publisher.publish(COMPLEX, PQRS_ID, AUTHOR, transition(PqrsStatus.SUBMITTED, PqrsStatus.RESOLVED),
                "   ");

        assertThat(notificationOf(capturedPayload()).get("body"))
                .isEqualTo("\"Tu PQRS\": ya puedes leer la respuesta de la administración.");
    }

    @Test
    void serializationFailureIsReportedAndNothingIsPublished() {
        when(mapper.writeValueAsString(any())).thenThrow(new IllegalStateException("mapper roto"));

        assertThatThrownBy(() -> publisher.publish(COMPLEX, PQRS_ID, AUTHOR,
                transition(PqrsStatus.SUBMITTED, PqrsStatus.RESOLVED), SUBJECT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No se pudo serializar el evento de cambio de estado de PQRS");

        verify(outbox, never()).enqueue(anyString(), anyString());
    }

    private static Pqrs.Transition transition(PqrsStatus from, PqrsStatus to) {
        return new Pqrs.Transition(from, to, "Respuesta administrativa", ADMIN, NOW);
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

    @SuppressWarnings("unchecked")
    private static Map<String, Object> dataOf(Map<String, Object> payload) {
        return (Map<String, Object>) payload.get("data");
    }
}
