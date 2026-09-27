package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client.Auth0User;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.InvalidAuthenticatedSubjectException;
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
import org.springframework.security.access.AccessDeniedException;
import org.hibernate.exception.ConstraintViolationException;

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

    @Test
    void promueveRolAuth0SoloParaUsuarioActivo() {
        Usuario existing = usuarioActivo();
        when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(existing));

        service.promoteRole(AUTH0_ID, "RESIDENT");

        verify(auth0Client).assignUserRole(AUTH0_ID, "RESIDENT");
    }

    @Test
    void rechazaRolDeUiUserSinLlamarAuth0() {
        assertThatThrownBy(() -> service.promoteRole(AUTH0_ID, "USER"))
                .isInstanceOf(IllegalArgumentException.class);

        verify(auth0Client, never()).assignUserRole(any(), any());
    }

    @Test
    void getByPublicIdCompletaPerfilDesdeAuth0SiNombreVacio() {
        Usuario usuarioSinPerfil = Usuario.of(AUTH0_ID, null, null, null, null);
        when(repository.findByPublicId(usuarioSinPerfil.getPublicId())).thenReturn(Optional.of(usuarioSinPerfil));
        when(auth0Client.findUserBySubject(AUTH0_ID))
                .thenReturn(Optional.of(new Auth0User(AUTH0_ID, EMAIL, NOMBRES)));

        UserResponse response = service.getByPublicId(usuarioSinPerfil.getPublicId());

        assertThat(response.nombres()).isEqualTo(NOMBRES);
        assertThat(response.email()).isEqualTo(EMAIL);
        verify(repository).saveAndFlush(usuarioSinPerfil);
    }

    @Test
    void getByPublicIdNoLlamaAuth0SiPerfilLocalCompleto() {
        Usuario completo = usuarioActivo();
        when(repository.findByPublicId(completo.getPublicId())).thenReturn(Optional.of(completo));

        UserResponse response = service.getByPublicId(completo.getPublicId());

        assertThat(response.nombres()).isEqualTo(NOMBRES);
        verify(auth0Client, never()).findUserBySubject(any());
        verify(repository, never()).saveAndFlush(any());
    }

    @Nested
    @DisplayName("JIT por subject autenticado")
    class Jit {

        @Test
        void subjectAusenteSeRechazaSinCrearUsuario() {
            assertThatThrownBy(() -> service.resolveAuthenticatedSubject(null))
                    .isInstanceOf(InvalidAuthenticatedSubjectException.class);
            assertThatThrownBy(() -> service.resolveAuthenticatedSubject("  "))
                    .isInstanceOf(InvalidAuthenticatedSubjectException.class);
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void usuarioNuevoSinPerfilEnAuth0SeCreaSinEmailNiNombre() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());
            when(auth0Client.findUserBySubject(AUTH0_ID)).thenReturn(Optional.empty());

            UUID id = service.resolveAuthenticatedSubject(AUTH0_ID);

            assertThat(id).isNotNull();
            assertThat(id.toString()).isNotEqualTo(AUTH0_ID);
            org.mockito.ArgumentCaptor<Usuario> saved = org.mockito.ArgumentCaptor.forClass(Usuario.class);
            verify(repository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getAuth0Subject()).isEqualTo(AUTH0_ID);
            assertThat(saved.getValue().getEmail()).isNull();
            assertThat(saved.getValue().getNombres()).isNull();
            verify(auth0Client, never()).findUserByEmail(any());
            verify(auth0Client, never()).createUser(any());
        }

        @Test
        void usuarioNuevoEspejaNombreYEmailDeAuth0() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());
            when(auth0Client.findUserBySubject(AUTH0_ID))
                    .thenReturn(Optional.of(new Auth0User(AUTH0_ID, EMAIL, NOMBRES)));

            UUID id = service.resolveAuthenticatedSubject(AUTH0_ID);

            assertThat(id).isNotNull();
            org.mockito.ArgumentCaptor<Usuario> saved = org.mockito.ArgumentCaptor.forClass(Usuario.class);
            verify(repository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
            assertThat(saved.getValue().getNombres()).isEqualTo(NOMBRES);
        }

        @Test
        void jitExistenteSinNombreSeCompletaDesdeAuth0() {
            Usuario jitUser = Usuario.ofAuthenticatedSubject(AUTH0_ID);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(jitUser));
            when(auth0Client.findUserBySubject(AUTH0_ID))
                    .thenReturn(Optional.of(new Auth0User(AUTH0_ID, EMAIL, NOMBRES)));

            UUID id = service.resolveAuthenticatedSubject(AUTH0_ID);

            assertThat(id).isEqualTo(jitUser.getPublicId());
            assertThat(jitUser.getNombres()).isEqualTo(NOMBRES);
            assertThat(jitUser.getEmail()).isEqualTo(EMAIL);
            verify(repository).saveAndFlush(jitUser);
        }

        @Test
        void existenteYSegundaLlamadaMantienenUuidSinMutarEstado() {
            Usuario existing = usuarioActivo();
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(existing));

            assertThat(service.resolveAuthenticatedSubject(AUTH0_ID)).isEqualTo(existing.getPublicId());
            assertThat(service.resolveAuthenticatedSubject(AUTH0_ID)).isEqualTo(existing.getPublicId());
            assertThat(existing.isActivo()).isTrue();
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void inactivoSeRechazaSinReactivarNiCrearOtraFila() {
            Usuario existing = usuarioActivo();
            existing.setActivo(false);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> service.resolveAuthenticatedSubject(AUTH0_ID))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(existing.isActivo()).isFalse();
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void llamadaRepetidaTrasCrearDevuelveMismoUuid() {
            AtomicReference<Usuario> saved = new AtomicReference<>();
            when(repository.findByAuth0Subject(AUTH0_ID))
                    .thenAnswer(inv -> Optional.ofNullable(saved.get()));
            when(repository.saveAndFlush(any())).thenAnswer(inv -> {
                Usuario user = inv.getArgument(0);
                saved.set(user);
                return user;
            });

            UUID first = service.resolveAuthenticatedSubject(AUTH0_ID);
            UUID second = service.resolveAuthenticatedSubject(AUTH0_ID);

            assertThat(second).isEqualTo(first);
            verify(repository).saveAndFlush(any());
        }

        @Test
        void carreraPorSubjectDevuelveUuidGanador() {
            Usuario winner = usuarioActivo();
            when(repository.findByAuth0Subject(AUTH0_ID))
                    .thenReturn(Optional.empty(), Optional.of(winner));
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException(
                    "subject duplicado", new ConstraintViolationException(
                    "unique", new SQLException("duplicate", "23505"), "users_user_id_key")));

            assertThat(service.resolveAuthenticatedSubject(AUTH0_ID)).isEqualTo(winner.getPublicId());
        }

        @Test
        void carreraConFilaGanadoraInactivaEs403() {
            Usuario winner = usuarioActivo();
            winner.setActivo(false);
            when(repository.findByAuth0Subject(AUTH0_ID))
                    .thenReturn(Optional.empty(), Optional.of(winner));
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException(
                    "subject duplicado", new ConstraintViolationException(
                    "unique", new SQLException("duplicate", "23505"), "users_user_id_key")));

            assertThatThrownBy(() -> service.resolveAuthenticatedSubject(AUTH0_ID))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(winner.isActivo()).isFalse();
        }

        @Test
        void otroConflictoDeIntegridadNoSeInterpretaComoCarrera() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());
            DataIntegrityViolationException error = new DataIntegrityViolationException(
                    "uuid duplicado", new ConstraintViolationException(
                    "unique", new SQLException("duplicate", "23505"), "uk_users_public_id"));
            when(repository.saveAndFlush(any())).thenThrow(error);

            assertThatThrownBy(() -> service.resolveAuthenticatedSubject(AUTH0_ID)).isSameAs(error);
        }
    }

    @Nested
    @DisplayName("Provisión (HU-039, idempotencia)")
    class Provision {

        @Test
        void provisionAdminCompletaPerfilDeUsuarioCreadoPorJit() {
            Usuario jitUser = Usuario.ofAuthenticatedSubject(AUTH0_ID);
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.of(auth0User()));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(jitUser));

            UserResponse response = service.provision(request());

            assertThat(response.email()).isEqualTo(EMAIL);
            assertThat(response.nombres()).isEqualTo(NOMBRES);
            assertThat(jitUser.getPublicId()).isNotNull();
            verify(auth0Client, never()).createUser(any());
        }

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
            assertThat(r.publicId()).isNotNull();
        }
    }

    @Nested
    @DisplayName("Staff (vigilante, createStaffUser)")
    class Staff {

        @Test
        @DisplayName("reenvío: email existente no toca Auth0 ni fija contraseña")
        void reenvioDevuelveExistenteSinTocarAuth0() {
            Usuario existente = usuarioActivo();
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(existente));

            UserResponse r = service.createStaffUser(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.publicId()).isEqualTo(existente.getPublicId());
            assertThat(r.created()).isFalse();
            verify(auth0Client, never()).findUserByEmail(any());
            verify(auth0Client, never()).createUser(any(), any(), any());
        }

        @Test
        @DisplayName("crea en Auth0 con name=\"nombres apellidos\" y password=telefono")
        void creaConNombreCompletoYPasswordExplicitos() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, NOMBRES + " " + APELLIDOS, TELEFONO)).thenReturn(auth0User());
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            UserResponse r = service.createStaffUser(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.publicId()).isNotNull();
            assertThat(r.created()).isTrue();
            assertThat(r.nombres()).isEqualTo(NOMBRES);
            verify(auth0Client).createUser(EMAIL, NOMBRES + " " + APELLIDOS, TELEFONO);
        }

        @Test
        @DisplayName("apellidos vacíos → name solo con nombres")
        void creaConNombreSinApellidos() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, NOMBRES, TELEFONO)).thenReturn(auth0User());
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            service.createStaffUser(new CreateUserRequest(EMAIL, NOMBRES, "   ", TELEFONO));

            verify(auth0Client).createUser(EMAIL, NOMBRES, TELEFONO);
        }

        @Test
        @DisplayName("telefono vacío → IllegalArgumentException")
        void rechazaTelefonoVacio() {
            assertThatThrownBy(() -> service.createStaffUser(
                    new CreateUserRequest(EMAIL, NOMBRES, APELLIDOS, "  ")))
                    .isInstanceOf(IllegalArgumentException.class);
            verify(auth0Client, never()).createUser(any(), any(), any());
        }
    }

    @Nested
    @DisplayName("Desactivación (HU-006) y consultas")
    class DeactivateGet {

        @Test
        @DisplayName("bloquea en Auth0 y luego marca activo=false")
        void desactivaAuth0ThenDb() {
            Usuario target = usuarioActivo();
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(target));
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            service.deactivate(AUTH0_ID);

            assertThat(target.isActivo()).isFalse();
            verify(auth0Client).setBlocked(AUTH0_ID, true);
        }

        @Test
        @DisplayName("usuario inexistente → 404")
        void inexistente404() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.get(AUTH0_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }
}
