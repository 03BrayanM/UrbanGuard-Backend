package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.config.RabbitProperties;
import co.edu.unicauca.community_service.dto.request.UpdatePqrsStatusRequest;
import co.edu.unicauca.community_service.dto.response.PqrsAdminDetailResponse;
import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.PqrsTransitionException;
import co.edu.unicauca.community_service.messaging.PqrsStatusChangedPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Decide cuándo se avisa al residente tras un cambio de estado: solo al cerrar
 * (resuelta o rechazada), nunca en el paso por {@code IN_PROGRESS} ni cuando el
 * administrador cierra su propia PQRS, y sin romper el cambio de estado si el
 * broker está caído.
 *
 * <p>Se usa el publicador real con un {@link RabbitTemplate} simulado para
 * verificar el efecto completo, no solo la llamada.
 */
class PqrsStatusUpdateServiceTests {

    private static final String EXCHANGE = "urbanguard.events";
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID PQRS_ID = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final UUID ADMIN = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-30T18:00:00Z");
    private static final String BEARER = "admin-token";
    private static final String SUBJECT = "Fuga de agua en el pasillo";

    private final PqrsAdminAccess access = mock(PqrsAdminAccess.class);
    private final PqrsStatusUpdateTransaction transaction = mock(PqrsStatusUpdateTransaction.class);
    private final PqrsAdminQueryService queries = mock(PqrsAdminQueryService.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final PqrsStatusChangedPublisher publisher = new PqrsStatusChangedPublisher(
            rabbit, new RabbitProperties(EXCHANGE), new ObjectMapper());

    private PqrsStatusUpdateService service;

    @BeforeEach
    void setUp() {
        service = new PqrsStatusUpdateService(access, transaction, queries, publisher,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(access.requireAdmin(COMPLEX, BEARER)).thenReturn(ADMIN);
        lenient().when(queries.toDetail(any(), any())).thenAnswer(invocation -> PqrsAdminDetailResponse.from(
                invocation.getArgument(0), "Residente", "Admin", List.of()));
    }

    @Test
    void resolvingNotifiesTheAuthorOnce() {
        Pqrs pqrs = pqrs(AUTHOR);
        givenTransition(pqrs, PqrsStatus.RESOLVED);

        PqrsAdminDetailResponse response = service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.RESOLVED, "Se reparó la fuga"), BEARER);

        assertThat(response.status()).isEqualTo(PqrsStatus.RESOLVED);
        String payload = capturedPayload();
        assertThat(payload)
                .contains("\"eventType\":\"community.pqrs.status_changed\"")
                .contains("\"title\":\"Tu PQRS fue resuelta\"")
                .contains("\"channel\":\"pqrs\"")
                .contains("\"priority\":\"HIGH\"")
                .contains("\"status\":\"RESOLVED\"")
                .contains("\"previousStatus\":\"SUBMITTED\"")
                .contains("\"deepLink\":\"urbanguard://pqrs/" + PQRS_ID + "\"")
                .contains(AUTHOR.toString());
        verify(rabbit).convertAndSend(eq(EXCHANGE), eq("community.pqrs.status_changed"), anyString());
    }

    @Test
    void rejectingNotifiesTheAuthorWithItsOwnTitle() {
        Pqrs pqrs = pqrs(AUTHOR);
        givenTransition(pqrs, PqrsStatus.REJECTED);

        service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.REJECTED, "No es competencia del conjunto"), BEARER);

        assertThat(capturedPayload())
                .contains("\"title\":\"Tu PQRS fue rechazada\"")
                .contains("\"status\":\"REJECTED\"");
    }

    @Test
    void movingToInProgressDoesNotNotify() {
        Pqrs pqrs = pqrs(AUTHOR);
        givenTransition(pqrs, PqrsStatus.IN_PROGRESS);

        service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.IN_PROGRESS, "Estamos revisando"), BEARER);

        verifyNoInteractions(rabbit);
    }

    @Test
    void anAdminClosingItsOwnPqrsDoesNotNotify() {
        Pqrs pqrs = pqrs(ADMIN);
        givenTransition(pqrs, PqrsStatus.RESOLVED);

        service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.RESOLVED, "Era mi propia solicitud"), BEARER);

        verifyNoInteractions(rabbit);
    }

    @Test
    void aBrokerFailureKeepsTheStatusChange() {
        Pqrs pqrs = pqrs(AUTHOR);
        givenTransition(pqrs, PqrsStatus.RESOLVED);
        doThrow(new AmqpException("broker caído"))
                .when(rabbit).convertAndSend(anyString(), anyString(), any(Object.class));

        PqrsAdminDetailResponse response = service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.RESOLVED, "Se reparó la fuga"), BEARER);

        assertThat(response.status()).isEqualTo(PqrsStatus.RESOLVED);
    }

    @Test
    void anInvalidTransitionPropagatesAndDoesNotNotify() {
        when(transaction.update(any(), any(), any(), any(), any(), any()))
                .thenThrow(new PqrsTransitionException(PqrsStatus.RESOLVED, PqrsStatus.IN_PROGRESS));

        assertThatThrownBy(() -> service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.IN_PROGRESS, "Tarde"), BEARER))
                .isInstanceOf(PqrsTransitionException.class);

        verify(rabbit, never()).convertAndSend(anyString(), anyString(), any(Object.class));
    }

    private Pqrs pqrs(UUID authorId) {
        return new Pqrs(PQRS_ID,
                new ResidentialComplex(COMPLEX, "Conjunto", "Calle 1", "Popayán", 10, null),
                authorId, PqrsType.CLAIM, SUBJECT, "Sale agua desde ayer", NOW);
    }

    /** Deja la PQRS en el destino y devuelve a la transacción la misma vista que produciría el flujo real. */
    private void givenTransition(Pqrs pqrs, PqrsStatus target) {
        Pqrs.Transition transition = pqrs.transitionTo(target, "Respuesta administrativa", ADMIN,
                NOW.plusSeconds(60));
        when(transaction.update(any(), any(), any(), any(), any(), any()))
                .thenReturn(new PqrsStatusUpdateTransaction.Result(pqrs, List.of(), transition));
    }

    private String capturedPayload() {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(rabbit).convertAndSend(anyString(), anyString(), captor.capture());
        return captor.getValue();
    }
}
