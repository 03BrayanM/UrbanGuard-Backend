package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class VisitorInvitationTransactionTests {
    private final UUID userId = UUID.randomUUID();
    private final UUID complexId = UUID.randomUUID();
    private final ResidentialComplex complex = new ResidentialComplex(
            complexId, "Conjunto", "Calle 1", "Popayán", 10, null);
    private final ResidentialComplexRepository complexes = mock(ResidentialComplexRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final VisitorInvitationRepository invitations = mock(VisitorInvitationRepository.class);
    private final VisitorInvitationTransaction transaction = new VisitorInvitationTransaction(
            complexes, memberships, invitations);

    @Test
    void persistsForResidentAndAdminWithTheirAuthenticatedUserId() {
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        for (MembershipRole role : new MembershipRole[] {MembershipRole.RESIDENT, MembershipRole.ADMIN}) {
            when(memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId))
                    .thenReturn(Optional.of(new Membership(userId, complex, role,
                            role == MembershipRole.RESIDENT ? "1" : null)));

            var saved = create();

            assertThat(saved.getCreatorUserId()).isEqualTo(userId);
            assertThat(saved.getComplex().getId()).isEqualTo(complexId);
            verify(invitations).saveAndFlush(saved);
        }
    }

    @Test
    void rejectsGuardAndMissingMembershipWithoutPersistence() {
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId))
                .thenReturn(Optional.of(new Membership(userId, complex, MembershipRole.GUARD, null)),
                        Optional.empty());

        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(this::create).isInstanceOfSatisfying(ApiException.class,
                    ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        }
        verify(invitations, never()).saveAndFlush(any());
    }

    @Test
    void preservesNotFoundForUnknownComplex() {
        when(complexes.findById(complexId)).thenReturn(Optional.empty());

        assertThatThrownBy(this::create).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(invitations, never()).saveAndFlush(any());
    }

    private co.edu.unicauca.community_service.entity.VisitorInvitation create() {
        return transaction.create(UUID.randomUUID(), userId, complexId, "Ana", 1,
                LocalDate.of(2026, 10, 1), "a".repeat(64), new byte[] {1}, new byte[12], 1,
                Instant.parse("2026-10-01T12:00:00Z"));
    }
}
