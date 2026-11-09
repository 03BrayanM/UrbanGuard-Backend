package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsStatusHistory;
import co.edu.unicauca.community_service.entity.PqrsType;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.PqrsRepository;
import co.edu.unicauca.community_service.repository.PqrsStatusHistoryRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PqrsResidentDetailServiceTests {
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final UUID PQRS_ID = UUID.randomUUID();
    private static final UUID ADMIN = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-30T18:00:00Z");
    private static final String BEARER = "resident-token";

    private final IdentityClient identity = mock(IdentityClient.class);
    private final ResidentialComplexRepository complexes = mock(ResidentialComplexRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final PqrsRepository pqrs = mock(PqrsRepository.class);
    private final PqrsStatusHistoryRepository history = mock(PqrsStatusHistoryRepository.class);
    private PqrsQueryService service;

    @BeforeEach
    void setUp() {
        service = new PqrsQueryService(identity, complexes, memberships, pqrs, history);
        when(identity.currentUserId(BEARER)).thenReturn(AUTHOR);
        when(complexes.existsById(COMPLEX)).thenReturn(true);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(AUTHOR, COMPLEX, MembershipRole.RESIDENT))
                .thenReturn(true);
    }

    @Test
    void ownerReceivesOwnUpdatesWithOnlyPublicFields() {
        Pqrs own = new Pqrs(PQRS_ID,
                new ResidentialComplex(COMPLEX, "Conjunto", "Calle", "Popayán", 10, null),
                AUTHOR, PqrsType.COMPLAINT, "Vecinos ruidosos", "Ruido nocturno", NOW);
        PqrsStatusHistory update = PqrsStatusHistory.from(PQRS_ID,
                own.transitionTo(PqrsStatus.IN_PROGRESS, "Estamos revisando", ADMIN, NOW.plusSeconds(60)));
        when(pqrs.findByIdAndComplex_IdAndAuthorId(PQRS_ID, COMPLEX, AUTHOR))
                .thenReturn(Optional.of(own));
        when(history.findByPqrsIdOrderByCreatedAtAscIdAsc(PQRS_ID)).thenReturn(List.of(update));

        var detail = service.detail(COMPLEX, PQRS_ID, BEARER);

        assertThat(detail.id()).isEqualTo(PQRS_ID);
        assertThat(detail.status()).isEqualTo(PqrsStatus.IN_PROGRESS);
        assertThat(detail.history()).hasSize(1);
        var entry = detail.history().getFirst();
        assertThat(entry.id()).isEqualTo(update.getId());
        assertThat(entry.fromStatus()).isEqualTo(PqrsStatus.SUBMITTED);
        assertThat(entry.toStatus()).isEqualTo(PqrsStatus.IN_PROGRESS);
        assertThat(entry.response()).isEqualTo("Estamos revisando");
        assertThat(entry.createdAt()).isEqualTo(NOW.plusSeconds(60));
        verify(pqrs).findByIdAndComplex_IdAndAuthorId(PQRS_ID, COMPLEX, AUTHOR);
        verify(history).findByPqrsIdOrderByCreatedAtAscIdAsc(PQRS_ID);
    }

    @Test
    void foreignOrMissingPqrsNeverTriggersHistoryLookup() {
        when(pqrs.findByIdAndComplex_IdAndAuthorId(PQRS_ID, COMPLEX, AUTHOR))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.detail(COMPLEX, PQRS_ID, BEARER))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(history);
    }

    @Test
    void missingResidentMembershipNeverReadsPqrsOrHistory() {
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(AUTHOR, COMPLEX, MembershipRole.RESIDENT))
                .thenReturn(false);

        assertThatThrownBy(() -> service.detail(COMPLEX, PQRS_ID, BEARER))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getStatus())
                        .isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(pqrs, history);
    }
}
