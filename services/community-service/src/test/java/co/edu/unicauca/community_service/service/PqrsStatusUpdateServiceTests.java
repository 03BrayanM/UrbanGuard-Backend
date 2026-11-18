package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.UpdatePqrsStatusRequest;
import co.edu.unicauca.community_service.dto.response.PqrsAdminDetailResponse;
import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.PqrsTransitionException;
import co.edu.unicauca.community_service.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Orquesta el cambio de estado: valida la entrada, exige administrador del
 * conjunto y delega la transición. El aviso al residente vive en la transacción
 * (misma unidad atómica que el cambio) y se cubre en
 * {@link PqrsStatusUpdateTransactionTests}.
 */
class PqrsStatusUpdateServiceTests {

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

    private PqrsStatusUpdateService service;

    @BeforeEach
    void setUp() {
        service = new PqrsStatusUpdateService(access, transaction, queries,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(access.requireAdmin(COMPLEX, BEARER)).thenReturn(ADMIN);
        lenient().when(queries.toDetail(any(), any())).thenAnswer(invocation -> PqrsAdminDetailResponse.from(
                invocation.getArgument(0), "Residente", "Admin", List.of()));
    }

    @Test
    void resolvingReturnsTheUpdatedDetail() {
        Pqrs pqrs = pqrs(AUTHOR);
        givenTransition(pqrs, PqrsStatus.RESOLVED);

        PqrsAdminDetailResponse response = service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.RESOLVED, "Se reparó la fuga"), BEARER);

        assertThat(response.status()).isEqualTo(PqrsStatus.RESOLVED);
    }

    @Test
    void rejectingReturnsTheUpdatedDetail() {
        Pqrs pqrs = pqrs(AUTHOR);
        givenTransition(pqrs, PqrsStatus.REJECTED);

        PqrsAdminDetailResponse response = service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.REJECTED, "No es competencia del conjunto"), BEARER);

        assertThat(response.status()).isEqualTo(PqrsStatus.REJECTED);
    }

    @Test
    void anInvalidTransitionPropagates() {
        when(transaction.update(any(), any(), any(), any(), any(), any()))
                .thenThrow(new PqrsTransitionException(PqrsStatus.RESOLVED, PqrsStatus.IN_PROGRESS));

        assertThatThrownBy(() -> service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.IN_PROGRESS, "Tarde"), BEARER))
                .isInstanceOf(PqrsTransitionException.class);
    }

    @Test
    void nullStatusIsRejected() {
        assertThatThrownBy(() -> service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(null, "Respuesta"), BEARER))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("El estado es obligatorio");
        verifyNoInteractions(access, transaction);
    }

    @Test
    void nullResponseIsRejected() {
        assertThatThrownBy(() -> service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.RESOLVED, null), BEARER))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("La respuesta es obligatoria");
        verifyNoInteractions(access, transaction);
    }

    @Test
    void blankResponseIsRejected() {
        assertThatThrownBy(() -> service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.RESOLVED, "   "), BEARER))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("La respuesta es obligatoria");
        verifyNoInteractions(access, transaction);
    }

    @Test
    void tooLongResponseIsRejected() {
        assertThatThrownBy(() -> service.update(COMPLEX, PQRS_ID,
                new UpdatePqrsStatusRequest(PqrsStatus.RESOLVED, "a".repeat(2001)), BEARER))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("supera 2000");
        verifyNoInteractions(access, transaction);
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
}
