package co.edu.unicauca.community_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.community_service.config.RabbitProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class PqrsCreatedPublisherTest {

    private static final String EXCHANGE = "urbanguard.events";
    private static final UUID COMPLEX_ID = UUID.randomUUID();
    private static final UUID PQRS_ID = UUID.randomUUID();
    private static final Instant CREATED_AT = Instant.parse("2026-11-01T14:00:00Z");

    @Mock RabbitTemplate rabbit;
    @Mock ObjectMapper mapper;

    private PqrsCreatedPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new PqrsCreatedPublisher(rabbit, new RabbitProperties(EXCHANGE), mapper);
    }

    @Test
    void publishesCreationForAdministratorsWithoutRequestDetails() throws Exception {
        when(mapper.writeValueAsString(any())).thenReturn("serialized-event");

        publisher.publish(COMPLEX_ID, PQRS_ID, CREATED_AT);

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(mapper).writeValueAsString(payloadCaptor.capture());
        JsonNode payload = new ObjectMapper().valueToTree(payloadCaptor.getValue());
        assertThat(payload.get("eventType").asString()).isEqualTo("community.pqrs.created");
        assertThat(payload.get("occurredAt").asString()).isEqualTo(CREATED_AT.toString());
        assertThat(payload.get("conjuntoId").asString()).isEqualTo(COMPLEX_ID.toString());
        assertThat(payload.get("audience").get("type").asString()).isEqualTo("ROLE");
        assertThat(payload.get("audience").get("role").asString()).isEqualTo("ADMIN");
        assertThat(payload.get("notification").get("title").asString()).isEqualTo("Nueva PQRS recibida");
        assertThat(payload.get("notification").get("channel").asString()).isEqualTo("pqrs");
        assertThat(payload.get("notification").get("priority").asString()).isEqualTo("HIGH");
        assertThat(payload.get("data").get("pqrsId").asString()).isEqualTo(PQRS_ID.toString());
        assertThat(payload.get("data").get("deepLink").asString())
                .isEqualTo("urbanguard://pqrs/admin/" + PQRS_ID);
        assertThat(payload.toString()).doesNotContain("description", "Detalle privado");

        verify(rabbit).convertAndSend(EXCHANGE, "community.pqrs.created", "serialized-event");
    }

    @Test
    void reportsSerializationFailureWithoutPublishing() throws Exception {
        when(mapper.writeValueAsString(any())).thenThrow(new IllegalStateException("mapper roto"));

        assertThatThrownBy(() -> publisher.publish(COMPLEX_ID, PQRS_ID, CREATED_AT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No se pudo serializar el evento de creación de PQRS");

        org.mockito.Mockito.verifyNoInteractions(rabbit);
    }
}
