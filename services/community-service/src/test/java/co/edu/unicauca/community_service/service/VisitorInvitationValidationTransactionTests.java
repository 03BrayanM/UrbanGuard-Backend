package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import co.edu.unicauca.community_service.dto.request.ValidateVisitorInvitationRequest;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;
import co.edu.unicauca.community_service.exception.VisitorInvitationValidationException;
import co.edu.unicauca.community_service.messaging.VisitorArrivalPublisher;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository.ValidationProjection;
import co.edu.unicauca.community_service.service.VisitorInvitationValidationTransaction.ValidationResult;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class VisitorInvitationValidationTransactionTests {
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID GUARD = UUID.randomUUID();
    private static final String CODE = "AAAAAAAAAAAAAAAAAAAAAA";
    private static final String HASH = "a".repeat(64);
    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    private static final LocalDate DATE = LocalDate.of(2026, 10, 1);
    private static final String BODY = "{\"code\":\"" + CODE + "\"}";

    @Mock ResidentialComplexRepository complexes;
    @Mock MembershipRepository memberships;
    @Mock VisitorInvitationRepository invitations;
    @Mock VisitorInvitationTokenHasher hasher;
    @Mock StrictRequestParser parser;
    @Mock Clock clock;
    @Mock ValidationProjection projection;
    @Mock VisitorArrivalPublisher arrivals;

    private VisitorInvitationValidationTransaction transaction;

    @BeforeEach
    void setUp() {
        transaction = new VisitorInvitationValidationTransaction(complexes, memberships, invitations,
                hasher, parser, new ObjectMapper(), clock, arrivals);
    }

    @Test
    void successfulValidationPublishesArrivalInsideTheTransaction() {
        ready();
        UUID invitationId = UUID.randomUUID();
        UUID creator = UUID.randomUUID();
        when(invitations.findValidationByHashAndComplex(HASH, COMPLEX)).thenReturn(Optional.of(projection));
        when(projection.getStatus()).thenReturn(VisitorInvitationStatus.ACTIVE);
        when(projection.getVisitDate()).thenReturn(DATE);
        when(projection.getId()).thenReturn(invitationId);
        when(projection.getCreatorUserId()).thenReturn(creator);
        when(projection.getVisitorName()).thenReturn("Ana");
        when(projection.getGuestCount()).thenReturn(2);
        when(invitations.consumeIfActiveToday(eq(HASH), eq(COMPLEX), eq(DATE), any())).thenReturn(1);
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T15:00:00Z"));
        when(clock.getZone()).thenReturn(ZONE);

        ValidationResult result = transaction.validate(COMPLEX, GUARD, BODY);

        assertThat(result.response().status()).isEqualTo(VisitorInvitationStatus.USED);
        assertThat(result.creatorUserId()).isEqualTo(creator);
        verify(arrivals).publishArrival(COMPLEX, invitationId, creator, "Ana", 2);
    }

    @Test
    void crossingBogotaMidnightBeforeConsumptionRejectsYesterdayWithoutUpdate() {
        ready();
        AtomicReference<Instant> time = new AtomicReference<>(Instant.parse("2026-10-02T04:59:59Z"));
        when(invitations.findValidationByHashAndComplex(HASH, COMPLEX)).thenAnswer(call -> {
            time.set(Instant.parse("2026-10-02T05:00:00Z"));
            return Optional.of(projection);
        });
        when(projection.getStatus()).thenReturn(VisitorInvitationStatus.ACTIVE);
        when(projection.getVisitDate()).thenReturn(DATE);
        when(clock.instant()).thenAnswer(call -> time.get());
        when(clock.getZone()).thenReturn(ZONE);

        assertThatThrownBy(() -> transaction.validate(COMPLEX, GUARD, BODY))
                .isInstanceOfSatisfying(VisitorInvitationValidationException.class, ex -> {
                    assertThat(ex.getReason()).isEqualTo("EXPIRED");
                    assertThat(ex.getStatus().value()).isEqualTo(410);
                });
        verify(invitations, never()).consumeIfActiveToday(any(), any(), any(), any());
    }

    @Test
    void failedConditionalUpdateReadsFreshUsedStateAndRejects() {
        ready();
        ValidationProjection fresh = org.mockito.Mockito.mock(ValidationProjection.class);
        when(invitations.findValidationByHashAndComplex(HASH, COMPLEX))
                .thenReturn(Optional.of(projection), Optional.of(fresh));
        when(projection.getStatus()).thenReturn(VisitorInvitationStatus.ACTIVE);
        when(projection.getVisitDate()).thenReturn(DATE);
        when(fresh.getStatus()).thenReturn(VisitorInvitationStatus.USED);
        when(clock.instant()).thenReturn(Instant.parse("2026-10-01T15:00:00Z"));
        when(clock.getZone()).thenReturn(ZONE);

        assertThatThrownBy(() -> transaction.validate(COMPLEX, GUARD, BODY))
                .isInstanceOfSatisfying(VisitorInvitationValidationException.class,
                        ex -> assertThat(ex.getReason()).isEqualTo("USED"));
        verify(invitations).consumeIfActiveToday(eq(HASH), eq(COMPLEX), eq(DATE), any());
        verify(invitations, org.mockito.Mockito.times(2)).findValidationByHashAndComplex(HASH, COMPLEX);
    }

    private void ready() {
        when(complexes.existsById(COMPLEX)).thenReturn(true);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(GUARD, COMPLEX, MembershipRole.GUARD))
                .thenReturn(true);
        when(parser.parse(BODY, ValidateVisitorInvitationRequest.class))
                .thenReturn(new ValidateVisitorInvitationRequest(CODE));
        when(hasher.hash(CODE)).thenReturn(HASH);
    }
}
