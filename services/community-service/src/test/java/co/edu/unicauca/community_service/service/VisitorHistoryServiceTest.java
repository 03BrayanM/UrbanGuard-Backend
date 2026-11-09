package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository.HistoryProjection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;

class VisitorHistoryServiceTest {
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID RESIDENT = UUID.randomUUID();
    private static final UUID MISSING = UUID.randomUUID();
    private static final Instant ENTRY = Instant.parse("2026-11-09T15:00:00Z");

    private final IdentityClient identity = mock(IdentityClient.class);
    private final ResidentialComplexRepository complexes = mock(ResidentialComplexRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final VisitorInvitationRepository invitations = mock(VisitorInvitationRepository.class);
    private final VisitorHistoryService service = new VisitorHistoryService(identity, complexes,
            memberships, invitations, Clock.fixed(ENTRY, ZoneId.of("America/Bogota")));

    @BeforeEach
    void authorize() {
        when(identity.currentUserId("jwt")).thenReturn(ACTOR);
        when(complexes.existsById(COMPLEX)).thenReturn(true);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ACTOR, COMPLEX, MembershipRole.ADMIN))
                .thenReturn(true);
    }

    @Test
    void enrichesDistinctCreatorsOnceAndMapsOnlyApprovedFields() {
        HistoryProjection first = projection(RESIDENT, "Primero");
        HistoryProjection second = projection(RESIDENT, "Segundo");
        HistoryProjection third = projection(MISSING, "Tercero");
        when(invitations.findHistory(eq(COMPLEX), eq(Instant.parse("2026-11-09T05:00:00Z")),
                eq(Instant.parse("2026-11-11T05:00:00Z")), any()))
                .thenReturn(new PageImpl<>(List.of(first, second, third), PageRequest.of(0, 20), 3));
        when(identity.findUser(RESIDENT)).thenReturn(Optional.of(new IdentityClient.UserDetails(
                "auth0|r", null, " Ana ", " Díaz ", null, true, null, null)));
        when(identity.findUser(MISSING)).thenReturn(Optional.empty());

        var result = service.list(COMPLEX, "jwt", "ADMIN", LocalDate.of(2026, 11, 9),
                LocalDate.of(2026, 11, 10), 0, 20);

        assertThat(result.totalElements()).isEqualTo(3);
        assertThat(result.content()).extracting(item -> item.creatorName())
                .containsExactly("Ana Díaz", "Ana Díaz", "Usuario");
        assertThat(result.content().getFirst().actualEntryAt()).isEqualTo(ENTRY);
        assertThat(result.content().getFirst().visitorName()).isEqualTo("Primero");
        verify(identity).findUser(RESIDENT);
        verify(identity).findUser(MISSING);
    }

    @Test
    void supportsOpenRangesAndEmptyPage() {
        when(invitations.findHistory(eq(COMPLEX), eq(null), eq(null), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        var empty = service.list(COMPLEX, "jwt", "ADMIN", null, null, 0, 20);
        assertThat(empty.content()).isEmpty();
        assertThat(empty.totalPages()).isZero();
        verify(identity, never()).findUser(any());

        when(invitations.findHistory(eq(COMPLEX), eq(Instant.parse("2026-11-09T05:00:00Z")),
                eq(null), any())).thenReturn(new PageImpl<>(List.of()));
        assertThat(service.list(COMPLEX, "jwt", "ADMIN", LocalDate.of(2026, 11, 9),
                null, 0, 20).content()).isEmpty();
        when(invitations.findHistory(eq(COMPLEX), eq(null),
                eq(Instant.parse("2026-11-10T05:00:00Z")), any()))
                .thenReturn(new PageImpl<>(List.of()));
        assertThat(service.list(COMPLEX, "jwt", "ADMIN", null,
                LocalDate.of(2026, 11, 9), 0, 20).content()).isEmpty();
    }

    @Test
    void rejectsInvalidPageSizeAndDateRangeBeforeDatabase() {
        for (int size : new int[] {0, 101}) {
            assertStatus(400, () -> service.list(COMPLEX, "jwt", "ADMIN", null, null, 0, size));
        }
        assertStatus(400, () -> service.list(COMPLEX, "jwt", "ADMIN", null, null, -1, 20));
        assertStatus(400, () -> service.list(COMPLEX, "jwt", "ADMIN",
                LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 9), 0, 20));
        assertStatus(400, () -> service.list(COMPLEX, "jwt", "ADMIN",
                null, LocalDate.MAX, 0, 20));
        verify(invitations, never()).findHistory(any(), any(), any(), any());
    }

    @Test
    void rejectsWrongRoleForeignComplexAndMissingComplex() {
        assertStatus(403, () -> service.list(COMPLEX, "jwt", "SUPERADMIN", null, null, 0, 20));
        assertStatus(403, () -> service.list(COMPLEX, "jwt", "RESIDENT", null, null, 0, 20));
        assertStatus(403, () -> service.list(COMPLEX, "jwt", "GUARD", null, null, 0, 20));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ACTOR, COMPLEX, MembershipRole.ADMIN))
                .thenReturn(false);
        assertStatus(403, () -> service.list(COMPLEX, "jwt", "ADMIN", null, null, 0, 20));
        when(complexes.existsById(COMPLEX)).thenReturn(false);
        assertStatus(404, () -> service.list(COMPLEX, "jwt", "ADMIN", null, null, 0, 20));
        verify(invitations, never()).findHistory(any(), any(), any(), any());
    }

    @Test
    void blankNameFallsBackAndTechnicalIdentityFailureIsPropagated() {
        HistoryProjection item = projection(RESIDENT, "Ana");
        when(invitations.findHistory(eq(COMPLEX), eq(null), eq(null), any()))
                .thenReturn(new PageImpl<>(List.of(item)));
        when(identity.findUser(RESIDENT)).thenReturn(Optional.of(new IdentityClient.UserDetails(
                "auth0|r", null, " ", null, null, true, null, null)));
        assertThat(service.list(COMPLEX, "jwt", "ADMIN", null, null, 0, 20)
                .content().getFirst().creatorName()).isEqualTo("Usuario");
        when(identity.findUser(RESIDENT)).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "Identidad no disponible"));
        assertStatus(503, () -> service.list(COMPLEX, "jwt", "ADMIN", null, null, 0, 20));
    }

    private HistoryProjection projection(UUID creator, String visitor) {
        HistoryProjection item = mock(HistoryProjection.class);
        when(item.getId()).thenReturn(UUID.randomUUID());
        when(item.getCreatorUserId()).thenReturn(creator);
        when(item.getVisitorName()).thenReturn(visitor);
        when(item.getGuestCount()).thenReturn(2);
        when(item.getUsedAt()).thenReturn(ENTRY);
        return item;
    }

    private void assertStatus(int status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getStatus().value()).isEqualTo(status));
    }
}
