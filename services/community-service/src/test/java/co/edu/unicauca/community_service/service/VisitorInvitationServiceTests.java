package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.config.VisitorTokenProperties;
import co.edu.unicauca.community_service.dto.request.CreateVisitorInvitationRequest;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.VisitorInvitation;
import co.edu.unicauca.community_service.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

class VisitorInvitationServiceTests {
    private static final UUID USER = UUID.randomUUID();
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final String JWT = "jwt";
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-10-01T05:00:00Z"), ZoneId.of("America/Bogota"));

    private IdentityClient identity;
    private VisitorInvitationTokenGenerator generator;
    private VisitorInvitationTokenHasher hasher;
    private VisitorInvitationTokenCipher cipher;
    private VisitorInvitationTransaction transaction;
    private VisitorInvitationService service;

    @BeforeEach
    void setUp() {
        identity = mock(IdentityClient.class);
        generator = mock(VisitorInvitationTokenGenerator.class);
        hasher = new VisitorInvitationTokenHasher();
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        cipher = new VisitorInvitationTokenCipher(new VisitorTokenProperties(key, 1));
        transaction = mock(VisitorInvitationTransaction.class);
        service = new VisitorInvitationService(identity, generator, hasher, cipher, transaction, CLOCK);
        when(identity.currentUserId(JWT)).thenReturn(USER);
    }

    @Test
    void acceptsTodayAndFutureAndReturnsOnlyApprovedFields() {
        when(generator.generate()).thenReturn("AAAAAAAAAAAAAAAAAAAAAA", "BBBBBBBBBBBBBBBBBBBBBB");
        when(transaction.create(any(), eq(USER), eq(COMPLEX), anyString(), anyInt(), any(), anyString(),
                any(), any(), eq(1), any())).thenAnswer(invocation -> invitation(invocation.getArgument(0),
                        invocation.getArgument(4), invocation.getArgument(5), invocation.getArgument(6),
                        invocation.getArgument(7), invocation.getArgument(8), invocation.getArgument(10)));

        var today = service.create(COMPLEX,
                new CreateVisitorInvitationRequest("  Ana  ", 2, LocalDate.of(2026, 10, 1)), JWT);
        var future = service.create(COMPLEX,
                new CreateVisitorInvitationRequest("Luis", 1, LocalDate.of(2026, 10, 10)), JWT);

        assertThat(today.code()).isEqualTo("AAAAAAAAAAAAAAAAAAAAAA");
        assertThat(today.visitDate()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(future.code()).isEqualTo("BBBBBBBBBBBBBBBBBBBBBB");
        verify(transaction).create(any(), eq(USER), eq(COMPLEX), eq("Ana"), eq(2),
                eq(LocalDate.of(2026, 10, 1)), anyString(), any(), any(), eq(1), any());
    }

    @Test
    void rejectsPastDateBeforeIdentityOrPersistence() {
        assertThatThrownBy(() -> service.create(COMPLEX,
                new CreateVisitorInvitationRequest("Ana", 1, LocalDate.of(2026, 9, 30)), JWT))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(identity, never()).currentUserId(anyString());
        verify(transaction, never()).create(any(), any(), any(), anyString(), anyInt(), any(),
                anyString(), any(), any(), anyInt(), any());
    }

    @Test
    void retriesOnlyApprovedUniqueConstraintsAndExhaustsAfterThreeAttempts() {
        when(generator.generate()).thenReturn("AAAAAAAAAAAAAAAAAAAAAA", "BBBBBBBBBBBBBBBBBBBBBB",
                "CCCCCCCCCCCCCCCCCCCCCC");
        DataIntegrityViolationException hashCollision = uniqueViolation("uq_visitor_invitations_token_hash");
        when(transaction.create(any(), any(), any(), anyString(), anyInt(), any(), anyString(), any(), any(),
                anyInt(), any())).thenThrow(hashCollision);

        assertThatThrownBy(() -> service.create(COMPLEX,
                new CreateVisitorInvitationRequest("Ana", 1, LocalDate.of(2026, 10, 1)), JWT))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR));
        verify(transaction, times(3)).create(any(), any(), any(), anyString(), anyInt(), any(), anyString(),
                any(), any(), anyInt(), any());
        verify(generator, times(3)).generate();
    }

    @Test
    void retriesIvCollisionButDoesNotRetryUnrelatedIntegrityFailure() {
        when(generator.generate()).thenReturn("AAAAAAAAAAAAAAAAAAAAAA", "BBBBBBBBBBBBBBBBBBBBBB");
        DataIntegrityViolationException ivCollision = uniqueViolation("uq_visitor_invitations_key_iv");
        when(transaction.create(any(), any(), any(), anyString(), anyInt(), any(), anyString(), any(), any(),
                anyInt(), any()))
                .thenThrow(ivCollision)
                .thenAnswer(invocation -> invitation(invocation.getArgument(0), invocation.getArgument(4),
                        invocation.getArgument(5), invocation.getArgument(6), invocation.getArgument(7),
                        invocation.getArgument(8), invocation.getArgument(10)));

        assertThat(service.create(COMPLEX,
                new CreateVisitorInvitationRequest("Ana", 1, LocalDate.of(2026, 10, 1)), JWT).code())
                .isEqualTo("BBBBBBBBBBBBBBBBBBBBBB");

        VisitorInvitationTransaction unrelated = mock(VisitorInvitationTransaction.class);
        VisitorInvitationService other = new VisitorInvitationService(identity, generator, hasher, cipher,
                unrelated, CLOCK);
        when(generator.generate()).thenReturn("CCCCCCCCCCCCCCCCCCCCCC");
        DataIntegrityViolationException unrelatedViolation = uniqueViolation("some_other_constraint");
        when(unrelated.create(any(), any(), any(), anyString(), anyInt(), any(), anyString(), any(), any(),
                anyInt(), any())).thenThrow(unrelatedViolation);
        assertThatThrownBy(() -> other.create(COMPLEX,
                new CreateVisitorInvitationRequest("Ana", 1, LocalDate.of(2026, 10, 1)), JWT))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR));
        verify(unrelated, times(1)).create(any(), any(), any(), anyString(), anyInt(), any(), anyString(),
                any(), any(), anyInt(), any());
    }

    private VisitorInvitation invitation(UUID id, Integer count, LocalDate date, String hash,
            byte[] ciphertext, byte[] iv, Instant createdAt) {
        ResidentialComplex complex = new ResidentialComplex(COMPLEX, "Conjunto", "Calle 1", "Popayán", 10, null);
        return new VisitorInvitation(id, complex, USER, "Ana", count, date, hash, ciphertext, iv, 1, createdAt);
    }

    private DataIntegrityViolationException uniqueViolation(String constraint) {
        PSQLException postgres = mock(PSQLException.class);
        ServerErrorMessage detail = mock(ServerErrorMessage.class);
        when(postgres.getSQLState()).thenReturn("23505");
        when(postgres.getServerErrorMessage()).thenReturn(detail);
        when(detail.getConstraint()).thenReturn(constraint);
        return new DataIntegrityViolationException("constraint", postgres);
    }
}
