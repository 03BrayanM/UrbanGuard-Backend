package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client.Auth0User;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.UpdateUserRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.ResourceNotFoundException;
import co.edu.unicauca.identity_service.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Unit tests de {@link UserService}. Auth0 SIEMPRE mockeado (§34): jamás llamadas
 * reales en tests. Enfocados en las reglas de negocio y el orden de la consistencia
 * Auth0-primero/DB-después (§19.2). Usuario puro: sin rol ni conjunto.
 */
@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository repository;

    @Mock
    private Auth0Client auth0Client;

    private UserService service;

    @BeforeEach
    void setUp() {
        lenient().when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        service = new UserService(repository, auth0Client);
    }

    private static final String EMAIL = "residente@example.com";
    private static final String NOMBRES = "Ana Lucía";
    private static final String APELLIDOS = "Gómez Pérez";
    private static final String TELEFONO = "+57 300 1234567";
    private static final String AUTH0_ID = "auth0|abc123";

    private static CreateUserRequest request() {
        return new CreateUserRequest(EMAIL, NOMBRES, APELLIDOS, TELEFONO);
    }

    private static Usuario usuarioActivo() {
        return Usuario.of(AUTH0_ID, EMAIL, NOMBRES, APELLIDOS, TELEFONO);
    }

    private static Auth0User auth0User() {
        return new Auth0User(AUTH0_ID, EMAIL);
    }

    @Nested
    @DisplayName("Provisión (HU-039, idempotencia)")
    class Provision {

        @Test
        @DisplayName("reenvío: si ya existe localmente, devuelve el existente sin tocar Auth0")
        void reenvioDevuelveExistente() {
            Usuario existente = usuarioActivo();
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(existente));

            UserResponse r = service.provision(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            verify(auth0Client, never()).findUserByEmail(any());
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("crea en Auth0 (solo email) y guarda local con los datos personales")
        void creaEnAuth0YGuardaLocal() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL)).thenReturn(auth0User());
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            UserResponse r = service.provision(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.email()).isEqualTo(EMAIL);
            assertThat(r.nombres()).isEqualTo(NOMBRES);
            assertThat(r.apellidos()).isEqualTo(APELLIDOS);
            assertThat(r.telefono()).isEqualTo(TELEFONO);
            assertThat(r.activo()).isTrue();
            verify(auth0Client).createUser(EMAIL);
        }

        @Test
        @DisplayName("si la cuenta ya existe en Auth0, la reutiliza y no duplica")
        void noDuplicaEnAuth0() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.of(auth0User()));

            UserResponse r = service.provision(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            verify(auth0Client, never()).createUser(any());
        }

        @Test
        @DisplayName("Auth0 caído → 503 y nada se guarda localmente")
        void auth0CaidoNoTocaLocal() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenThrow(
                    new Auth0Exception(HttpStatus.SERVICE_UNAVAILABLE, "Auth0 no disponible", "AUTH0_UNAVAILABLE"));

            assertThatThrownBy(() -> service.provision(request()))
                    .isInstanceOf(Auth0Exception.class)
                    .satisfies(e -> assertThat(((Auth0Exception) e).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("carrera B0001 en Auth0 → se recupera re-buscando por email")
        void carreraEnAuth0SeRecupera() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL))
                    .thenReturn(Optional.empty())                       // primer intento: no existe
                    .thenReturn(Optional.of(auth0User()));              // tras la carrera, ya existe
            when(auth0Client.createUser(EMAIL))
                    .thenThrow(new Auth0Exception(HttpStatus.CONFLICT, "duplicado", "B0001"));
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            UserResponse r = service.provision(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
        }

        @Test
        @DisplayName("carrera local (UNIQUE email) → devuelve el ganador, no falla")
        void carreraLocalDevuelveGanador() {
            Usuario ganador = usuarioActivo();
            when(repository.findByEmailIgnoreCase(EMAIL))
                    .thenReturn(Optional.empty())                       // primer check: no existe
                    .thenReturn(Optional.of(ganador));                  // tras la carrera: ya existe
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL)).thenReturn(auth0User());
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicado"));

            UserResponse r = service.provision(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
        }
    }

    @Nested
    @DisplayName("Desactivación (HU-006) y consultas")
    class DeactivateGet {

        @Test
        @DisplayName("bloquea en Auth0 y luego marca activo=false")
        void desactivaAuth0ThenDb() {
            Usuario target = usuarioActivo();
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(target));
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            service.deactivate(AUTH0_ID);

            assertThat(target.isActivo()).isFalse();
            verify(auth0Client).setBlocked(AUTH0_ID, true);
        }

        @Test
        @DisplayName("usuario inexistente → 404")
        void inexistente404() {
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.get(AUTH0_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("Perfil propio GET/PUT /me (JIT provisioning)")
    class PerfilPropio {

        private static Jwt jwt(String sub, String email) {
            return new Jwt("token", Instant.now(), Instant.now().plusSeconds(3600),
                    Map.of("alg", "RS256"),
                    Map.of("sub", sub, "email", email));
        }

        @Test
        @DisplayName("GET /me: usuario existente → devuelve el perfil sin guardar")
        void getMeExistenteDevuelvePerfil() {
            Usuario existente = usuarioActivo();
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(existente));

            UserResponse r = service.getMe(jwt(AUTH0_ID, EMAIL));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.email()).isEqualTo(EMAIL);
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("GET /me: usuario nuevo → crea con email del JWT y datos personales en null")
        void getMeNuevoCreaConNulls() {
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.empty());

            UserResponse r = service.getMe(jwt(AUTH0_ID, EMAIL));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.email()).isEqualTo(EMAIL);
            assertThat(r.nombres()).isNull();
            assertThat(r.apellidos()).isNull();
            assertThat(r.telefono()).isNull();
            assertThat(r.activo()).isTrue();
            verify(repository).saveAndFlush(any());
        }

        @Test
        @DisplayName("GET /me: carrera local (dos llamadas casi simultáneas) → devuelve el ganador, no duplica ni falla 500")
        void getMeCarreraDevuelveGanador() {
            Usuario ganador = usuarioActivo();
            when(repository.findByUserId(AUTH0_ID))
                    .thenReturn(Optional.empty())                       // primer check: no existe
                    .thenReturn(Optional.of(ganador));                  // tras la carrera: ya existe
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicado"));

            UserResponse r = service.getMe(jwt(AUTH0_ID, EMAIL));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
        }

        @Test
        @DisplayName("PUT /me: actualización parcial solo aplica los campos no nulos")
        void putMeAplicaSoloNoNulos() {
            Usuario existente = usuarioActivo();
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(existente));
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            UserResponse r = service.updateMe(jwt(AUTH0_ID, EMAIL), new UpdateUserRequest(null, null, "+57 320 000"));

            assertThat(r.nombres()).isEqualTo(NOMBRES);
            assertThat(r.apellidos()).isEqualTo(APELLIDOS);
            assertThat(r.telefono()).isEqualTo("+57 320 000");
        }

        @Test
        @DisplayName("PUT /me: usuario inexistente o desactivado → 404")
        void putMeInexistente404() {
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateMe(jwt(AUTH0_ID, EMAIL),
                    new UpdateUserRequest("X", null, null)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }
}