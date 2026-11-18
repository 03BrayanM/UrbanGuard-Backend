package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationValidationResponse;
import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;
import co.edu.unicauca.community_service.service.VisitorInvitationValidationTransaction.ValidationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * El arribo se encola en el outbox dentro de
 * {@link VisitorInvitationValidationTransaction}; el servicio solo resuelve el
 * guardia y devuelve la respuesta.
 */
@ExtendWith(MockitoExtension.class)
class VisitorInvitationValidationServiceTest {
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID GUARD = UUID.randomUUID();
    private static final UUID INVITATION = UUID.randomUUID();
    private static final UUID CREATOR = UUID.randomUUID();

    @Mock IdentityClient identity;
    @Mock VisitorInvitationValidationTransaction transaction;
    @InjectMocks VisitorInvitationValidationService service;

    @Test
    void successReturnsTheValidationResult() {
        VisitorInvitationValidationResponse response = new VisitorInvitationValidationResponse(
                INVITATION, "Ana", 3, LocalDate.of(2026, 10, 1), VisitorInvitationStatus.USED,
                Instant.parse("2026-10-01T15:00:00Z"));
        when(identity.currentUserId("jwt")).thenReturn(GUARD);
        when(transaction.validate(COMPLEX, GUARD, "{}")).thenReturn(new ValidationResult(response, CREATOR));

        VisitorInvitationValidationResponse result = service.validate(COMPLEX, "{}", "jwt");

        assertThat(result).isSameAs(response);
    }

    @Test
    void failurePropagates() {
        when(identity.currentUserId("jwt")).thenReturn(GUARD);
        when(transaction.validate(COMPLEX, GUARD, "{}")).thenThrow(new RuntimeException("token inválido"));

        assertThatThrownBy(() -> service.validate(COMPLEX, "{}", "jwt")).isInstanceOf(RuntimeException.class);
    }
}
