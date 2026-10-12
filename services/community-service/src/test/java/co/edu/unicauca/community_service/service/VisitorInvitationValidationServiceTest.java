package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationValidationResponse;
import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;
import co.edu.unicauca.community_service.messaging.VisitorArrivalPublisher;
import co.edu.unicauca.community_service.service.VisitorInvitationValidationTransaction.ValidationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class VisitorInvitationValidationServiceTest {
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID GUARD = UUID.randomUUID();
    private static final UUID INVITATION = UUID.randomUUID();
    private static final UUID CREATOR = UUID.randomUUID();

    @Mock IdentityClient identity;
    @Mock VisitorInvitationValidationTransaction transaction;
    @Mock VisitorArrivalPublisher arrivals;
    @InjectMocks VisitorInvitationValidationService service;

    @Test
    void successPublishesArrivalWithCreator() {
        VisitorInvitationValidationResponse response = new VisitorInvitationValidationResponse(
                INVITATION, "Ana", 3, LocalDate.of(2026, 10, 1), VisitorInvitationStatus.USED,
                Instant.parse("2026-10-01T15:00:00Z"));
        when(identity.currentUserId("jwt")).thenReturn(GUARD);
        when(transaction.validate(COMPLEX, GUARD, "{}")).thenReturn(new ValidationResult(response, CREATOR));

        VisitorInvitationValidationResponse result = service.validate(COMPLEX, "{}", "jwt");

        assertThat(result).isSameAs(response);
        verify(arrivals).publishArrival(COMPLEX, INVITATION, CREATOR, "Ana", 3);
    }

    @Test
    void failureDoesNotPublish() {
        when(identity.currentUserId("jwt")).thenReturn(GUARD);
        when(transaction.validate(COMPLEX, GUARD, "{}")).thenThrow(new RuntimeException("broker no"));

        assertThatThrownBy(() -> service.validate(COMPLEX, "{}", "jwt")).isInstanceOf(RuntimeException.class);
        verify(arrivals, never()).publishArrival(eq(COMPLEX), eq(INVITATION), eq(CREATOR), eq("Ana"), eq(3));
    }

    @Test
    void brokerFailureDoesNotBreakValidation() {
        VisitorInvitationValidationResponse response = new VisitorInvitationValidationResponse(
                INVITATION, "Ana", 1, LocalDate.of(2026, 10, 1), VisitorInvitationStatus.USED,
                Instant.parse("2026-10-01T15:00:00Z"));
        when(identity.currentUserId("jwt")).thenReturn(GUARD);
        when(transaction.validate(COMPLEX, GUARD, "{}")).thenReturn(new ValidationResult(response, CREATOR));
        doThrow(new RuntimeException("broker caído")).when(arrivals)
                .publishArrival(COMPLEX, INVITATION, CREATOR, "Ana", 1);

        VisitorInvitationValidationResponse result = service.validate(COMPLEX, "{}", "jwt");

        assertThat(result).isSameAs(response);
    }
}
