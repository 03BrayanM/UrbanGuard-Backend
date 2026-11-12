package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreatePqrsRequest;
import co.edu.unicauca.community_service.dto.response.CreatePqrsResponse;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;
import co.edu.unicauca.community_service.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.postgresql.util.PSQLException;
import org.postgresql.util.PSQLState;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * La creación delega la transacción y el encolado del aviso en
 * {@link PqrsTransaction}; aquí se cubre la orquestación y la idempotencia.
 */
@ExtendWith(MockitoExtension.class)
class PqrsServiceTests {

    private static final UUID COMPLEX_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID PQRS_ID = UUID.randomUUID();
    private static final Instant CREATED_AT = Instant.parse("2026-11-01T14:00:00Z");
    private static final String IDEMPOTENCY_KEY = "request-1";
    private static final String BEARER = "resident-token";

    @Mock IdentityClient identity;
    @Mock PqrsFingerprint fingerprint;
    @Mock PqrsTransaction transaction;

    private final CreatePqrsRequest request =
            new CreatePqrsRequest(PqrsType.PETITION, "Asunto", "Descripción");
    private final CreatePqrsResponse response = new CreatePqrsResponse(
            PQRS_ID, PqrsType.PETITION, "Asunto", "Descripción", PqrsStatus.SUBMITTED, CREATED_AT);

    private PqrsService service;

    @BeforeEach
    void setUp() {
        service = new PqrsService(identity, fingerprint, transaction,
                Clock.fixed(CREATED_AT, ZoneOffset.UTC));
    }

    @Test
    void returnsTheResponseWhenTheTransactionCreatesANewPqrs() {
        givenAuthorAndFingerprint();
        when(transaction.create(COMPLEX_ID, AUTHOR_ID, IDEMPOTENCY_KEY, "fingerprint", request, CREATED_AT))
                .thenReturn(new PqrsTransaction.CreationResult(response, true));

        assertThat(service.create(COMPLEX_ID, IDEMPOTENCY_KEY, request, BEARER)).isEqualTo(response);
    }

    @Test
    void idempotentReplayReturnsTheOriginalResponse() {
        givenAuthorAndFingerprint();
        when(transaction.create(COMPLEX_ID, AUTHOR_ID, IDEMPOTENCY_KEY, "fingerprint", request, CREATED_AT))
                .thenReturn(new PqrsTransaction.CreationResult(response, false));

        assertThat(service.create(COMPLEX_ID, IDEMPOTENCY_KEY, request, BEARER)).isEqualTo(response);
    }

    @Test
    void invalidIdempotencyKeyIsRejectedBeforeTouchingTheDatabase() {
        assertThatThrownBy(() -> service.create(COMPLEX_ID, "con espacios", request, BEARER))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Idempotency-Key inválida");

        verifyNoInteractions(identity, fingerprint, transaction);
    }

    @Test
    void nonKeyIntegrityFailureIsRethrown() {
        givenAuthorAndFingerprint();
        when(transaction.create(COMPLEX_ID, AUTHOR_ID, IDEMPOTENCY_KEY, "fingerprint", request, CREATED_AT))
                .thenThrow(new DataIntegrityViolationException("otro", new RuntimeException("boom")));

        assertThatThrownBy(() -> service.create(COMPLEX_ID, IDEMPOTENCY_KEY, request, BEARER))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void psqlFailureWithoutServerMessageIsRethrown() {
        givenAuthorAndFingerprint();
        when(transaction.create(COMPLEX_ID, AUTHOR_ID, IDEMPOTENCY_KEY, "fingerprint", request, CREATED_AT))
                .thenThrow(new DataIntegrityViolationException("psql",
                        new PSQLException("sin mensaje", PSQLState.UNIQUE_VIOLATION)));

        assertThatThrownBy(() -> service.create(COMPLEX_ID, IDEMPOTENCY_KEY, request, BEARER))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void givenAuthorAndFingerprint() {
        when(identity.currentUserId(BEARER)).thenReturn(AUTHOR_ID);
        when(fingerprint.hash(request)).thenReturn("fingerprint");
    }
}
