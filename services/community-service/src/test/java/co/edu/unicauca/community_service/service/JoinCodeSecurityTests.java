package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

class JoinCodeSecurityTests {
    private static final String SECRET = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

    @Test
    void secureGeneratorUsesOnlyApprovedAlphabetAndProducesDifferentCodes() {
        JoinCodeGenerator generator = new JoinCodeGenerator();
        Set<String> outputs = IntStream.range(0, 256).mapToObj(i -> generator.generate())
                .peek(code -> assertThat(code).matches("[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{6}"))
                .collect(Collectors.toSet());
        assertThat(outputs.size()).isGreaterThan(1);
    }

    @Test
    void hmacRequiresValidSecretAndNormalizesCase() {
        assertThatThrownBy(() -> new JoinCodeHasher(""))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JoinCodeHasher("not-base64"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JoinCodeHasher(Base64.getEncoder().encodeToString(new byte[31])))
                .isInstanceOf(IllegalStateException.class);
        JoinCodeHasher hasher = new JoinCodeHasher(SECRET);
        assertThat(hasher.hash("k7m3px")).isEqualTo(hasher.hash("K7M3PX"))
                .matches("[0-9a-f]{64}");
        assertThat(hasher.hash("K7M3PX")).isNotEqualTo(hasher.hash("K7M3PY"));
    }

    @Test
    void onlyHashUniqueViolationIsRetriedInAnotherTransactionInvocation() {
        IdentityClient identity = mock(IdentityClient.class);
        JoinCodeGenerator generator = mock(JoinCodeGenerator.class);
        JoinCodeRotationTransaction rotation = mock(JoinCodeRotationTransaction.class);
        JoinCodeHasher hasher = new JoinCodeHasher(SECRET);
        UUID user = UUID.randomUUID();
        UUID complex = UUID.randomUUID();
        when(identity.currentUserId("jwt")).thenReturn(user);
        when(generator.generate()).thenReturn("K7M3PX", "R4S5TN");
        String firstHash = hasher.hash("K7M3PX");
        String secondHash = hasher.hash("R4S5TN");
        DataIntegrityViolationException hashConflict = uniqueViolation("uq_join_codes_code_hash");
        when(rotation.rotate(user, complex, firstHash))
                .thenThrow(hashConflict);
        when(rotation.rotate(user, complex, secondHash)).thenReturn(Instant.parse("2026-09-14T03:30:00Z"));

        assertThat(new JoinCodeService(identity, generator, hasher, rotation).generate(complex, "jwt").code())
                .isEqualTo("R4S5TN");
        verify(rotation).rotate(user, complex, firstHash);
        verify(rotation).rotate(user, complex, secondHash);

        JoinCodeRotationTransaction otherConstraint = mock(JoinCodeRotationTransaction.class);
        DataIntegrityViolationException activeComplexConflict = uniqueViolation("uq_join_codes_active_complex");
        when(otherConstraint.rotate(user, complex, firstHash))
                .thenThrow(activeComplexConflict);
        when(generator.generate()).thenReturn("K7M3PX");
        assertThatThrownBy(() -> new JoinCodeService(identity, generator, hasher, otherConstraint)
                .generate(complex, "jwt"))
                .isInstanceOf(DataIntegrityViolationException.class);
        verify(otherConstraint, times(1)).rotate(user, complex, firstHash);
    }

    @Test
    void hasherRechazaCodigosConFormatoInvalido() {
        JoinCodeHasher hasher = new JoinCodeHasher(SECRET);

        assertThatThrownBy(() -> hasher.hash("K7M3"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Formato de código de vinculación inválido");
        assertThatThrownBy(() -> hasher.hash("K7M3PXY"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Formato de código de vinculación inválido");
        assertThatThrownBy(() -> hasher.hash("K7M3P0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Formato de código de vinculación inválido");
    }

    @Test
    void agotaLosOchoIntentosAnteColisionDeHashYDevuelve500() {
        IdentityClient identity = mock(IdentityClient.class);
        JoinCodeGenerator generator = mock(JoinCodeGenerator.class);
        JoinCodeRotationTransaction rotation = mock(JoinCodeRotationTransaction.class);
        JoinCodeHasher hasher = new JoinCodeHasher(SECRET);
        UUID user = UUID.randomUUID();
        UUID complex = UUID.randomUUID();
        when(identity.currentUserId("jwt")).thenReturn(user);
        when(generator.generate()).thenReturn("K7M3PX");
        DataIntegrityViolationException hashConflict = uniqueViolation("uq_join_codes_code_hash");
        when(rotation.rotate(eq(user), eq(complex), anyString())).thenThrow(hashConflict);

        assertThatThrownBy(() -> new JoinCodeService(identity, generator, hasher, rotation)
                .generate(complex, "jwt"))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR));
        verify(rotation, times(8)).rotate(eq(user), eq(complex), eq(hasher.hash("K7M3PX")));
    }

    @Test
    void reintentaAnteColisionInternaDeHashSinAgotarIntentos() {
        IdentityClient identity = mock(IdentityClient.class);
        JoinCodeGenerator generator = mock(JoinCodeGenerator.class);
        JoinCodeRotationTransaction rotation = mock(JoinCodeRotationTransaction.class);
        JoinCodeHasher hasher = new JoinCodeHasher(SECRET);
        UUID user = UUID.randomUUID();
        UUID complex = UUID.randomUUID();
        when(identity.currentUserId("jwt")).thenReturn(user);
        when(generator.generate()).thenReturn("K7M3PX", "R4S5TN");
        when(rotation.rotate(eq(user), eq(complex), anyString()))
                .thenThrow(new JoinCodeCollisionException())
                .thenReturn(Instant.parse("2026-09-14T03:30:00Z"));

        assertThat(new JoinCodeService(identity, generator, hasher, rotation)
                .generate(complex, "jwt").code()).isEqualTo("R4S5TN");
        verify(rotation, times(2)).rotate(eq(user), eq(complex), anyString());
    }

    @Test
    void noReintentaCuandoLaViolacionNoTraeDetalleDePostgres() {
        IdentityClient identity = mock(IdentityClient.class);
        JoinCodeGenerator generator = mock(JoinCodeGenerator.class);
        JoinCodeRotationTransaction rotation = mock(JoinCodeRotationTransaction.class);
        JoinCodeHasher hasher = new JoinCodeHasher(SECRET);
        PSQLException postgres = mock(PSQLException.class);
        when(postgres.getSQLState()).thenReturn("23505");
        when(postgres.getServerErrorMessage()).thenReturn(null);
        when(identity.currentUserId("jwt")).thenReturn(UUID.randomUUID());
        when(generator.generate()).thenReturn("K7M3PX");
        when(rotation.rotate(any(UUID.class), any(UUID.class), anyString()))
                .thenThrow(new DataIntegrityViolationException("sin detalle", postgres));

        assertThatThrownBy(() -> new JoinCodeService(identity, generator, hasher, rotation)
                .generate(UUID.randomUUID(), "jwt"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private DataIntegrityViolationException uniqueViolation(String constraint) {
        PSQLException postgres = mock(PSQLException.class);
        ServerErrorMessage detail = mock(ServerErrorMessage.class);
        when(postgres.getSQLState()).thenReturn("23505");
        when(postgres.getServerErrorMessage()).thenReturn(detail);
        when(detail.getConstraint()).thenReturn(constraint);
        return new DataIntegrityViolationException("constraint conflict", postgres);
    }
}
