package co.edu.unicauca.identity_service.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import co.edu.unicauca.identity_service.entity.Usuario;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.context.ActiveProfiles;

/**
 * Tests del repository con H2 en modo PostgreSQL (solo test scope, §14).
 * H2 ofrece velocidad y aislamiento, aceptando sus límites: el dialecto no es
 * idéntico a PostgreSQL real, por lo que la restricción UNIQUE se valida aquí
 * pero el esquema definitivo se gobierna en dev/prod vía Flyway.
 */
@DataJpaTest
@ActiveProfiles("test")
class UserRepositoryTest {

    @Autowired
    private UserRepository repository;

    @Test
    void guardaYConsultaPorUserIdYEmail() {
        Usuario u = Usuario.of("auth0|uno", "   ResidentE@Example.com ", "Ana", "Pérez", "+57300");
        repository.saveAndFlush(u);

        assertThat(repository.findByAuth0Subject("auth0|uno")).isPresent();
        // El email se normaliza (trim + minúsculas) en @PrePersist.
        assertThat(repository.findByEmailIgnoreCase("residente@example.com")).isPresent();
    }

    @Test
    void emailEsUnicoInclusoSensibleAMayusculas() {
        repository.saveAndFlush(Usuario.of("auth0|a", "mismo@example.com", "A", "A", null));

        assertThatThrownBy(() ->
                repository.saveAndFlush(Usuario.of("auth0|b", "MISMO@example.com", "B", "B", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void userIdEsUnico() {
        repository.saveAndFlush(Usuario.of("auth0|dup", "a@example.com", "A", "A", null));

        assertThatThrownBy(() ->
                repository.saveAndFlush(Usuario.of("auth0|dup", "b@example.com", "B", "B", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void jitPermiteEmailAusenteYGeneraUuidUnico() {
        Usuario first = repository.saveAndFlush(Usuario.ofAuthenticatedSubject("auth0|jit1"));
        Usuario second = repository.saveAndFlush(Usuario.ofAuthenticatedSubject("auth0|jit2"));

        assertThat(first.getEmail()).isNull();
        assertThat(second.getEmail()).isNull();
        assertThat(first.getPublicId()).isNotEqualTo(second.getPublicId());
        assertThat(repository.findByAuth0Subject("auth0|jit1").orElseThrow().getPublicId())
                .isEqualTo(first.getPublicId());
    }

    @Test
    void uuidEsUnicoEnPersistencia() {
        Usuario first = repository.saveAndFlush(Usuario.ofAuthenticatedSubject("auth0|uuid1"));
        Usuario second = Usuario.ofAuthenticatedSubject("auth0|uuid2");
        ReflectionTestUtils.setField(second, "publicId", first.getPublicId());

        assertThatThrownBy(() -> repository.saveAndFlush(second))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void listadoActivos() {
        repository.saveAndFlush(Usuario.of("auth0|a1", "a1@example.com", "A", "A", null));
        repository.saveAndFlush(Usuario.of("auth0|a2", "a2@example.com", "B", "B", null));
        Usuario inactivo = Usuario.of("auth0|i1", "i1@example.com", "C", "C", null);
        inactivo.setActivo(false);
        repository.saveAndFlush(inactivo);

        List<Usuario> activos = repository.findAllByActivoTrue();
        assertThat(activos).hasSize(2).extracting(Usuario::getAuth0Subject)
                .containsExactlyInAnyOrder("auth0|a1", "auth0|a2");
    }
}
