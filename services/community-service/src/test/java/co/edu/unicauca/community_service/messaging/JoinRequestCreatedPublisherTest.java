package co.edu.unicauca.community_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.community_service.service.CommunityEventOutboxPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class JoinRequestCreatedPublisherTest {

    private static final UUID COMPLEX_ID = UUID.randomUUID();
    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final Instant CREATED_AT = Instant.parse("2026-11-19T14:00:00Z");

    @Mock CommunityEventOutboxPublisher outbox;
    @Mock ObjectMapper mapper;

    private JoinRequestCreatedPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new JoinRequestCreatedPublisher(outbox, mapper);
    }

    @Test
    void publishesHighPriorityEventForAdministratorsWithUnitLabel() throws Exception {
        when(mapper.writeValueAsString(any())).thenReturn("serialized-join-request");

        publisher.publish(COMPLEX_ID, REQUEST_ID, " Torre A - 302 ", CREATED_AT);

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(mapper).writeValueAsString(payloadCaptor.capture());
        JsonNode payload = new ObjectMapper().valueToTree(payloadCaptor.getValue());
        assertThat(payload.get("eventType").asString()).isEqualTo("requests.created");
        assertThat(payload.get("occurredAt").asString()).isEqualTo(CREATED_AT.toString());
        assertThat(payload.get("conjuntoId").asString()).isEqualTo(COMPLEX_ID.toString());
        assertThat(payload.get("audience").get("type").asString()).isEqualTo("ROLE");
        assertThat(payload.get("audience").get("role").asString()).isEqualTo("ADMIN");
        assertThat(payload.get("notification").get("title").asString()).isEqualTo("Nueva solicitud de vinculación");
        assertThat(payload.get("notification").get("body").asString())
                .isEqualTo("Hay una nueva solicitud de vinculación para la unidad Torre A - 302.");
        assertThat(payload.get("notification").get("channel").asString()).isEqualTo("requests");
        assertThat(payload.get("notification").get("priority").asString()).isEqualTo("HIGH");
        assertThat(payload.get("data").get("requestId").asString()).isEqualTo(REQUEST_ID.toString());
        assertThat(payload.get("data").get("deepLink").asString()).isEqualTo("urbanguard://requests/admin");

        verify(outbox).enqueue("requests.created", "serialized-join-request");
    }

    @Test
    void usesGenericBodyWhenUnitLabelIsBlank() throws Exception {
        when(mapper.writeValueAsString(any())).thenReturn("serialized-join-request");

        publisher.publish(COMPLEX_ID, REQUEST_ID, "   ", CREATED_AT);

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(mapper).writeValueAsString(payloadCaptor.capture());
        JsonNode payload = new ObjectMapper().valueToTree(payloadCaptor.getValue());
        assertThat(payload.get("notification").get("body").asString())
                .isEqualTo("Hay una nueva solicitud de vinculación pendiente por revisar.");
    }

    @Test
    void usesGenericBodyWhenUnitLabelIsNull() throws Exception {
        when(mapper.writeValueAsString(any())).thenReturn("serialized-join-request");

        publisher.publish(COMPLEX_ID, REQUEST_ID, null, CREATED_AT);

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(mapper).writeValueAsString(payloadCaptor.capture());
        JsonNode payload = new ObjectMapper().valueToTree(payloadCaptor.getValue());
        assertThat(payload.get("notification").get("body").asString())
                .isEqualTo("Hay una nueva solicitud de vinculación pendiente por revisar.");
    }

    @Test
    void reportsSerializationFailureWithoutPublishing() throws Exception {
        when(mapper.writeValueAsString(any())).thenThrow(new IllegalStateException("mapper roto"));

        assertThatThrownBy(() -> publisher.publish(COMPLEX_ID, REQUEST_ID, "101", CREATED_AT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No se pudo serializar el evento de creación de solicitud");

        verifyNoInteractions(outbox);
    }
}
