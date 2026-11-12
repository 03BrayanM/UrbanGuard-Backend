package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.messaging.PqrsStatusChangedPublisher;
import co.edu.unicauca.community_service.repository.PqrsRepository;
import co.edu.unicauca.community_service.repository.PqrsStatusHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * La transacción aplica el cambio, guarda el historial y encola el aviso en el
 * outbox dentro de la misma unidad atómica.
 */
@ExtendWith(MockitoExtension.class)
class PqrsStatusUpdateTransactionTests {

    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID PQRS_ID = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final UUID ADMIN = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-30T18:00:00Z");
    private static final String SUBJECT = "Fuga de agua en el pasillo";

    @Mock PqrsRepository pqrs;
    @Mock PqrsStatusHistoryRepository history;
    @Mock PqrsStatusChangedPublisher publisher;

    private PqrsStatusUpdateTransaction transaction;

    @BeforeEach
    void setUp() {
        transaction = new PqrsStatusUpdateTransaction(pqrs, history, publisher);
    }

    @Test
    void notifiableTransitionPublishesForTheAuthor() {
        Pqrs found = pqrs(AUTHOR);
        givenStored(found);

        PqrsStatusUpdateTransaction.Result result = transaction.update(COMPLEX, PQRS_ID, ADMIN,
                PqrsStatus.RESOLVED, "Se reparó la fuga", NOW);

        assertThat(result.pqrs().getStatus()).isEqualTo(PqrsStatus.RESOLVED);
        verify(publisher).publish(eq(COMPLEX), eq(PQRS_ID), eq(AUTHOR),
                any(Pqrs.Transition.class), eq(SUBJECT));
    }

    @Test
    void anAdminClosingItsOwnPqrsDoesNotPublish() {
        givenStored(pqrs(ADMIN));

        transaction.update(COMPLEX, PQRS_ID, ADMIN, PqrsStatus.RESOLVED, "Era mi solicitud", NOW);

        verifyNoInteractions(publisher);
    }

    @Test
    void missingPqrsIsNotFound() {
        when(pqrs.findForUpdate(PQRS_ID, COMPLEX)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transaction.update(COMPLEX, PQRS_ID, ADMIN,
                PqrsStatus.RESOLVED, "ok", NOW))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("PQRS no encontrada");
        verifyNoInteractions(publisher);
    }

    private void givenStored(Pqrs found) {
        when(pqrs.findForUpdate(PQRS_ID, COMPLEX)).thenReturn(Optional.of(found));
        when(history.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(history.findByPqrsIdOrderByCreatedAtAscIdAsc(PQRS_ID)).thenReturn(List.of());
    }

    private Pqrs pqrs(UUID authorId) {
        return new Pqrs(PQRS_ID,
                new ResidentialComplex(COMPLEX, "Conjunto", "Calle 1", "Popayán", 10, null),
                authorId, PqrsType.CLAIM, SUBJECT, "Sale agua desde ayer", NOW);
    }
}
