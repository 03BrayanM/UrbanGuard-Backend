package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doReturn;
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
import co.edu.unicauca.community_service.dto.response.VisitorInvitationFunctionalStatus;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository.CodeMaterialProjection;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository.MetadataProjection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;

class VisitorInvitationQueryServiceTests {
    private static final UUID USER = UUID.fromString("31d34ce4-ad99-4d8d-b1fb-350d329c5032");
    private static final UUID COMPLEX = UUID.fromString("e4689037-b8ed-42b6-8721-5c632f5e6897");
    private static final UUID INVITATION = UUID.fromString("a6a40e73-930d-41b9-9af5-d84301d957ad");
    private static final String JWT = "jwt";
    private static final String CODE = "AAAAAAAAAAAAAAAAAAAAAA";
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 1);
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-10-01T05:00:00Z"), ZoneId.of("America/Bogota"));

    private IdentityClient identity;
    private ResidentialComplexRepository complexes;
    private MembershipRepository memberships;
    private VisitorInvitationRepository invitations;
    private VisitorInvitationTokenCipher cipher;
    private VisitorInvitationTokenHasher hasher;
    private VisitorInvitationQueryService service;

    @BeforeEach
    void setUp() {
        identity = mock(IdentityClient.class);
        complexes = mock(ResidentialComplexRepository.class);
        memberships = mock(MembershipRepository.class);
        invitations = mock(VisitorInvitationRepository.class);
        cipher = mock(VisitorInvitationTokenCipher.class);
        hasher = mock(VisitorInvitationTokenHasher.class);
        service = new VisitorInvitationQueryService(identity, complexes, memberships, invitations,
                cipher, hasher, CLOCK);

        when(identity.currentUserId(JWT)).thenReturn(USER);
        when(complexes.existsById(COMPLEX)).thenReturn(true);
        Membership resident = mock(Membership.class);
        when(resident.getRole()).thenReturn(MembershipRole.RESIDENT);
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(USER, COMPLEX))
                .thenReturn(Optional.of(resident));
    }

    @Test
    void listsMetadataAndDerivesAllFunctionalStatusesWithUsedPrecedence() {
        MetadataProjection programmed = metadata(UUID.randomUUID(), TODAY.plusDays(1),
                VisitorInvitationStatus.ACTIVE, null);
        MetadataProjection active = metadata(UUID.randomUUID(), TODAY,
                VisitorInvitationStatus.ACTIVE, null);
        MetadataProjection expired = metadata(UUID.randomUUID(), TODAY.minusDays(1),
                VisitorInvitationStatus.ACTIVE, null);
        Instant usedAt = Instant.parse("2026-09-30T12:00:00Z");
        MetadataProjection used = metadata(UUID.randomUUID(), TODAY.plusDays(10),
                VisitorInvitationStatus.USED, usedAt);
        when(invitations.findAllMetadataByComplexAndCreator(COMPLEX, USER))
                .thenReturn(List.of(programmed, active, expired, used));

        var result = service.list(COMPLEX, JWT);

        assertThat(result).extracting(response -> response.status()).containsExactly(
                VisitorInvitationFunctionalStatus.PROGRAMMED,
                VisitorInvitationFunctionalStatus.ACTIVE,
                VisitorInvitationFunctionalStatus.EXPIRED,
                VisitorInvitationFunctionalStatus.USED);
        assertThat(result.get(3).usedAt()).isEqualTo(usedAt);
        verify(cipher, never()).decrypt(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyInt());

        InOrder authorization = inOrder(identity, complexes, memberships, invitations);
        authorization.verify(identity).currentUserId(JWT);
        authorization.verify(complexes).existsById(COMPLEX);
        authorization.verify(memberships).findByUserIdAndComplex_IdAndActiveTrue(USER, COMPLEX);
        authorization.verify(invitations).findAllMetadataByComplexAndCreator(COMPLEX, USER);
    }

    @Test
    void derivesStatusUsingConfiguredZoneImmediatelyBeforeAndAfterMidnight() {
        MetadataProjection projection = metadata(INVITATION, TODAY,
                VisitorInvitationStatus.ACTIVE, null);
        when(invitations.findAllMetadataByComplexAndCreator(COMPLEX, USER))
                .thenReturn(List.of(projection));
        ZoneId zone = ZoneId.of("America/Bogota");
        VisitorInvitationQueryService beforeMidnight = serviceWithClock(Clock.fixed(
                Instant.parse("2026-10-02T04:59:59Z"), zone));
        VisitorInvitationQueryService afterMidnight = serviceWithClock(Clock.fixed(
                Instant.parse("2026-10-02T05:00:00Z"), zone));

        assertThat(beforeMidnight.list(COMPLEX, JWT).getFirst().status())
                .isEqualTo(VisitorInvitationFunctionalStatus.ACTIVE);
        assertThat(afterMidnight.list(COMPLEX, JWT).getFirst().status())
                .isEqualTo(VisitorInvitationFunctionalStatus.EXPIRED);
    }

    @Test
    void rejectsUnknownComplexAndMissingMembershipBeforeQuery() {
        when(complexes.existsById(COMPLEX)).thenReturn(false);
        assertStatus(() -> service.list(COMPLEX, JWT), HttpStatus.NOT_FOUND);
        verify(memberships, never()).findByUserIdAndComplex_IdAndActiveTrue(USER, COMPLEX);

        when(complexes.existsById(COMPLEX)).thenReturn(true);
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(USER, COMPLEX))
                .thenReturn(Optional.empty());
        assertStatus(() -> service.list(COMPLEX, JWT), HttpStatus.FORBIDDEN);
        verify(invitations, never()).findAllMetadataByComplexAndCreator(COMPLEX, USER);
    }

    @Test
    void returnsScopedDetailAndHidesMissingOrForeignInvitationAsNotFound() {
        MetadataProjection projection = metadata(INVITATION, TODAY.plusDays(1),
                VisitorInvitationStatus.ACTIVE, null);
        when(invitations.findMetadataByIdAndComplexAndCreator(INVITATION, COMPLEX, USER))
                .thenReturn(Optional.of(projection));

        var detail = service.detail(COMPLEX, INVITATION, JWT);
        assertThat(detail.invitationId()).isEqualTo(INVITATION);
        assertThat(detail.visitorName()).isEqualTo("Ana");
        assertThat(detail.status()).isEqualTo(VisitorInvitationFunctionalStatus.PROGRAMMED);
        verify(cipher, never()).decrypt(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyInt());

        when(invitations.findMetadataByIdAndComplexAndCreator(INVITATION, COMPLEX, USER))
                .thenReturn(Optional.empty());
        assertStatus(() -> service.detail(COMPLEX, INVITATION, JWT), HttpStatus.NOT_FOUND);
    }

    @Test
    void recoversAvailableCodeAndVerifiesFinalHash() {
        CodeMaterialProjection projection = codeMaterial(VisitorInvitationStatus.ACTIVE, TODAY.plusDays(1));
        when(invitations.findCodeMaterialByIdAndComplexAndCreator(INVITATION, COMPLEX, USER))
                .thenReturn(Optional.of(projection));
        doReturn(CODE).when(cipher).decrypt(any(), any(), any(), anyInt());
        when(hasher.matches(CODE, projection.getTokenHash())).thenReturn(true);

        assertThat(service.code(COMPLEX, INVITATION, JWT).code()).isEqualTo(CODE);
        verify(hasher).matches(CODE, projection.getTokenHash());
    }

    @Test
    void rejectsUsedAndExpiredCodesWithSameGoneResponseBeforeDecrypting() {
        CodeMaterialProjection used = codeMaterial(VisitorInvitationStatus.USED, TODAY.plusDays(1));
        when(invitations.findCodeMaterialByIdAndComplexAndCreator(INVITATION, COMPLEX, USER))
                .thenReturn(Optional.of(used));
        assertGone(() -> service.code(COMPLEX, INVITATION, JWT));

        CodeMaterialProjection expired = codeMaterial(VisitorInvitationStatus.ACTIVE, TODAY.minusDays(1));
        when(invitations.findCodeMaterialByIdAndComplexAndCreator(INVITATION, COMPLEX, USER))
                .thenReturn(Optional.of(expired));
        assertGone(() -> service.code(COMPLEX, INVITATION, JWT));

        verify(cipher, never()).decrypt(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void returnsNotFoundForMissingCodeMaterial() {
        when(invitations.findCodeMaterialByIdAndComplexAndCreator(INVITATION, COMPLEX, USER))
                .thenReturn(Optional.empty());
        assertStatus(() -> service.code(COMPLEX, INVITATION, JWT), HttpStatus.NOT_FOUND);
    }

    @Test
    void sanitizesCipherAndHashFailures() {
        CodeMaterialProjection projection = codeMaterial(VisitorInvitationStatus.ACTIVE, TODAY);
        when(invitations.findCodeMaterialByIdAndComplexAndCreator(INVITATION, COMPLEX, USER))
                .thenReturn(Optional.of(projection));
        doThrow(new IllegalStateException("tag detail"))
                .when(cipher).decrypt(any(), any(), any(), anyInt());
        assertRecoveryFailure(() -> service.code(COMPLEX, INVITATION, JWT));

        doReturn(CODE).when(cipher).decrypt(any(), any(), any(), anyInt());
        when(hasher.matches(CODE, projection.getTokenHash())).thenReturn(false);
        assertRecoveryFailure(() -> service.code(COMPLEX, INVITATION, JWT));
    }

    private MetadataProjection metadata(UUID id, LocalDate date, VisitorInvitationStatus status, Instant usedAt) {
        MetadataProjection projection = mock(MetadataProjection.class);
        when(projection.getId()).thenReturn(id);
        when(projection.getVisitorName()).thenReturn("Ana");
        when(projection.getGuestCount()).thenReturn(2);
        when(projection.getVisitDate()).thenReturn(date);
        when(projection.getStatus()).thenReturn(status);
        when(projection.getCreatedAt()).thenReturn(Instant.parse("2026-10-01T15:00:00Z"));
        when(projection.getUsedAt()).thenReturn(usedAt);
        return projection;
    }

    private CodeMaterialProjection codeMaterial(VisitorInvitationStatus status, LocalDate date) {
        CodeMaterialProjection projection = mock(CodeMaterialProjection.class);
        when(projection.getId()).thenReturn(INVITATION);
        when(projection.getVisitDate()).thenReturn(date);
        when(projection.getStatus()).thenReturn(status);
        when(projection.getTokenHash()).thenReturn("a".repeat(64));
        when(projection.getEncryptedToken()).thenReturn(new byte[] {1, 2, 3});
        when(projection.getEncryptionIv()).thenReturn(new byte[12]);
        when(projection.getEncryptionKeyVersion()).thenReturn(1);
        return projection;
    }

    private void assertGone(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation)
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.GONE);
                    assertThat(ex.getMessage()).isEqualTo("El código de la invitación ya no está disponible.");
                });
    }

    private VisitorInvitationQueryService serviceWithClock(Clock testClock) {
        return new VisitorInvitationQueryService(identity, complexes, memberships, invitations,
                cipher, hasher, testClock);
    }

    private void assertRecoveryFailure(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation)
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                    assertThat(ex.getMessage()).isEqualTo("No fue posible recuperar el código de la invitación");
                    assertThat(ex.getMessage()).doesNotContain("tag", "hash", "AES", "GCM");
                });
    }

    private void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation, HttpStatus status) {
        assertThatThrownBy(operation)
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getStatus()).isEqualTo(status));
    }
}
