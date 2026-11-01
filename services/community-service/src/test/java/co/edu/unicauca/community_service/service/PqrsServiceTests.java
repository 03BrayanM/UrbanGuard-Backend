package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
import co.edu.unicauca.community_service.messaging.PqrsCreatedPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;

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
    @Mock PqrsCreatedPublisher publisher;

    private final CreatePqrsRequest request =
            new CreatePqrsRequest(PqrsType.PETITION, "Asunto", "Descripción");
    private final CreatePqrsResponse response = new CreatePqrsResponse(
            PQRS_ID, PqrsType.PETITION, "Asunto", "Descripción", PqrsStatus.SUBMITTED, CREATED_AT);

    private PqrsService service;

    @BeforeEach
    void setUp() {
        service = new PqrsService(identity, fingerprint, transaction, publisher,
                Clock.fixed(CREATED_AT, ZoneOffset.UTC));
        when(identity.currentUserId(BEARER)).thenReturn(AUTHOR_ID);
        when(fingerprint.hash(request)).thenReturn("fingerprint");
    }

    @Test
    void publishesOnlyWhenTransactionCreatedANewPqrs() {
        when(transaction.create(COMPLEX_ID, AUTHOR_ID, IDEMPOTENCY_KEY, "fingerprint", request, CREATED_AT))
                .thenReturn(new PqrsTransaction.CreationResult(response, true));

        assertThat(service.create(COMPLEX_ID, IDEMPOTENCY_KEY, request, BEARER)).isEqualTo(response);

        verify(publisher).publish(COMPLEX_ID, PQRS_ID, CREATED_AT);
    }

    @Test
    void idempotentReplayDoesNotPublishAgain() {
        when(transaction.create(COMPLEX_ID, AUTHOR_ID, IDEMPOTENCY_KEY, "fingerprint", request, CREATED_AT))
                .thenReturn(new PqrsTransaction.CreationResult(response, false));

        assertThat(service.create(COMPLEX_ID, IDEMPOTENCY_KEY, request, BEARER)).isEqualTo(response);

        verify(publisher, never()).publish(COMPLEX_ID, PQRS_ID, CREATED_AT);
    }

    @Test
    void brokerFailureDoesNotChangeTheSuccessfulCreationResult() {
        when(transaction.create(COMPLEX_ID, AUTHOR_ID, IDEMPOTENCY_KEY, "fingerprint", request, CREATED_AT))
                .thenReturn(new PqrsTransaction.CreationResult(response, true));
        doThrow(new AmqpException("broker no disponible"))
                .when(publisher).publish(COMPLEX_ID, PQRS_ID, CREATED_AT);

        assertThat(service.create(COMPLEX_ID, IDEMPOTENCY_KEY, request, BEARER)).isEqualTo(response);

        verify(publisher).publish(COMPLEX_ID, PQRS_ID, CREATED_AT);
    }
}
