package co.edu.unicauca.identity_service.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.enums.Rol;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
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
        Usuario u = Usuario.of("auth0|uno", "   ResidentE@Example.com ", Rol.RESIDENT, 1L);
        repository.saveAndFlush(u);

        assertThat(repository.findByUserId("auth0|uno")).isPresent();
        // El email se normaliza (trim + minúsculas) en @PrePersist.
        assertThat(repository.findByEmailIgnoreCase("residente@example.com")).isPresent();
    }

    @Test
    void emailEsUnicoInclusoSensibleAMayusculas() {
        repository.saveAndFlush(Usuario.of("auth0|a", "mismo@example.com", Rol.RESIDENT, 1L));

        assertThatThrownBy(() ->
                repository.saveAndFlush(Usuario.of("auth0|b", "MISMO@example.com", Rol.RESIDENT, 1L)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void userIdEsUnico() {
        repository.saveAndFlush(Usuario.of("auth0|dup", "a@example.com", Rol.RESIDENT, 1L));

        assertThatThrownBy(() ->
                repository.saveAndFlush(Usuario.of("auth0|dup", "b@example.com", Rol.GUARD, 1L)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void listadoPorConjuntoYActivoConFiltroDeRol() {
        repository.saveAndFlush(Usuario.of("auth0|r1", "r1@example.com", Rol.RESIDENT, 1L));
        repository.saveAndFlush(Usuario.of("auth0|v1", "v1@example.com", Rol.GUARD, 1L));
        Usuario inactivo = Usuario.of("auth0|r2", "r2@example.com", Rol.RESIDENT, 1L);
        inactivo.setActivo(false);
        repository.saveAndFlush(inactivo);
        repository.saveAndFlush(Usuario.of("auth0|r3", "r3@example.com", Rol.RESIDENT, 2L));

        List<Usuario> delConjunto1 = repository.findAllByConjuntoIdAndActivoTrue(1L);
        assertThat(delConjunto1).hasSize(2).extracting(Usuario::getUserId)
                .containsExactlyInAnyOrder("auth0|r1", "auth0|v1");

        List<Usuario> residentes = repository.findAllByConjuntoIdAndRolAndActivoTrue(1L, Rol.RESIDENT);
        assertThat(residentes).hasSize(1).extracting(Usuario::getUserId).containsExactly("auth0|r1");
    }
}