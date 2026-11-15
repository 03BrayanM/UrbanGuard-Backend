package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client.Auth0User;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.exception.AccountDisabledException;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.BadRequestException;
import co.edu.unicauca.identity_service.exception.ExternalServiceException;
import co.edu.unicauca.identity_service.exception.InvalidAuthenticatedSubjectException;
import co.edu.unicauca.identity_service.exception.ResourceNotFoundException;
import co.edu.unicauca.identity_service.exception.SelfDeactivationException;
import co.edu.unicauca.identity_service.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.hibernate.exception.ConstraintViolationException;
import co.edu.unicauca.identity_service.exception.PasswordChangeNotAllowedException;
import co.edu.unicauca.identity_service.exception.ReauthenticationRequiredException;
import java.time.Instant;
import static org.mockito.Mockito.mock;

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
                    .isInstanceOf(AccountDisabledException.class);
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
                    .isInstanceOf(AccountDisabledException.class);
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

        @Test
        void shouldContinueJitWhenAuth0ProfileLookupFails() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());
            when(auth0Client.findUserBySubject(AUTH0_ID))
                    .thenThrow(new Auth0Exception(HttpStatus.SERVICE_UNAVAILABLE, "Auth0 no disponible", "AUTH0_UNAVAILABLE"));

            UUID id = service.resolveAuthenticatedSubject(AUTH0_ID);

            assertThat(id).isNotNull();
            org.mockito.ArgumentCaptor<Usuario> saved = org.mockito.ArgumentCaptor.forClass(Usuario.class);
            verify(repository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getAuth0Subject()).isEqualTo(AUTH0_ID);
            assertThat(saved.getValue().getEmail()).isNull();
            assertThat(saved.getValue().getNombres()).isNull();
        }

        @Test
        void shouldMirrorOnlyEmailWhenAuth0NameIsBlank() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());
            when(auth0Client.findUserBySubject(AUTH0_ID))
                    .thenReturn(Optional.of(new Auth0User(AUTH0_ID, EMAIL, "   ")));

            service.resolveAuthenticatedSubject(AUTH0_ID);

            org.mockito.ArgumentCaptor<Usuario> saved = org.mockito.ArgumentCaptor.forClass(Usuario.class);
            verify(repository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
            assertThat(saved.getValue().getNombres()).isNull();
        }

        @Test
        void shouldMirrorOnlyNameWhenAuth0EmailIsBlank() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());
            when(auth0Client.findUserBySubject(AUTH0_ID))
                    .thenReturn(Optional.of(new Auth0User(AUTH0_ID, "  ", NOMBRES)));

            service.resolveAuthenticatedSubject(AUTH0_ID);

            org.mockito.ArgumentCaptor<Usuario> saved = org.mockito.ArgumentCaptor.forClass(Usuario.class);
            verify(repository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getNombres()).isEqualTo(NOMBRES);
            assertThat(saved.getValue().getEmail()).isNull();
        }

        @Test
        void shouldNotPersistWhenAuth0ProfileIsCompletelyBlank() {
            Usuario jitUser = Usuario.ofAuthenticatedSubject(AUTH0_ID);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(jitUser));
            when(auth0Client.findUserBySubject(AUTH0_ID))
                    .thenReturn(Optional.of(new Auth0User(AUTH0_ID, "  ", "  ")));

            UUID id = service.resolveAuthenticatedSubject(AUTH0_ID);

            assertThat(id).isEqualTo(jitUser.getPublicId());
            assertThat(jitUser.getEmail()).isNull();
            assertThat(jitUser.getNombres()).isNull();
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void shouldRethrowSubjectConflictWhenWinnerDisappeared() {
            DataIntegrityViolationException error = new DataIntegrityViolationException(
                    "subject duplicado", new ConstraintViolationException(
                    "unique", new SQLException("duplicate", "23505"), "users_user_id_key"));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty(), Optional.empty());
            when(repository.saveAndFlush(any())).thenThrow(error);

            assertThatThrownBy(() -> service.resolveAuthenticatedSubject(AUTH0_ID)).isSameAs(error);
        }

        @Test
        void shouldDetectSubjectConflictNestedInNonHibernateCause() {
            DataIntegrityViolationException error = new DataIntegrityViolationException(
                    "subject duplicado", new IllegalStateException("envuelto",
                    new ConstraintViolationException(
                            "unique", new SQLException("duplicate", "23505"), "USERS_USER_ID_KEY")));
            Usuario winner = usuarioActivo();
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty(), Optional.of(winner));
            when(repository.saveAndFlush(any())).thenThrow(error);

            assertThat(service.resolveAuthenticatedSubject(AUTH0_ID)).isEqualTo(winner.getPublicId());
        }

        @Test
        void shouldMirrorEmailWhenAuth0NameIsNull() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());
            when(auth0Client.findUserBySubject(AUTH0_ID)).thenReturn(Optional.of(auth0User()));

            service.resolveAuthenticatedSubject(AUTH0_ID);

            org.mockito.ArgumentCaptor<Usuario> saved = org.mockito.ArgumentCaptor.forClass(Usuario.class);
            verify(repository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
            assertThat(saved.getValue().getNombres()).isNull();
        }

        @Test
        void shouldRethrowWhenConflictChainHasNoConstraintViolation() {
            DataIntegrityViolationException error = new DataIntegrityViolationException(
                    "otro fallo", new IllegalStateException("sin constraint declarada"));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());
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

        @Test
        void shouldReturnExistingBySubjectWithoutRewritingProfile() {
            Usuario yaRegistrado = usuarioActivo();
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.of(auth0User()));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(yaRegistrado));

            UserResponse r = service.provision(request());

            assertThat(r.publicId()).isEqualTo(yaRegistrado.getPublicId());
            assertThat(r.nombres()).isEqualTo(NOMBRES);
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void shouldReturnWinnerFoundBySubjectAfterLocalConflict() {
            Usuario winner = Usuario.ofAuthenticatedSubject(AUTH0_ID);
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty(), Optional.of(winner));
            when(repository.saveAndFlush(any()))
                    .thenThrow(new DataIntegrityViolationException("duplicado"))
                    .thenAnswer(inv -> inv.getArgument(0));

            UserResponse r = service.provision(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.email()).isEqualTo(EMAIL);
            assertThat(r.nombres()).isEqualTo(NOMBRES);
        }

        @Test
        void shouldFailWhenEmailWinnerBelongsToAnotherSubject() {
            Usuario otro = Usuario.of("auth0|otro", "otro@example.com", NOMBRES, APELLIDOS, TELEFONO);
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty(), Optional.of(otro));
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty(), Optional.empty());
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicado"));

            assertThatThrownBy(() -> service.provision(request()))
                    .isInstanceOf(ExternalServiceException.class)
                    .satisfies(e -> assertThat(((ExternalServiceException) e).getStatus())
                            .isEqualTo(HttpStatus.BAD_GATEWAY));
        }

        @Test
        void shouldFailWhenNoWinnerExistsAfterLocalConflict() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty(), Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty(), Optional.empty());
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicado"));

            assertThatThrownBy(() -> service.provision(request()))
                    .isInstanceOf(ExternalServiceException.class)
                    .satisfies(e -> assertThat(((ExternalServiceException) e).getStatus())
                            .isEqualTo(HttpStatus.BAD_GATEWAY));
        }

        @Test
        void shouldRethrowAuth0DuplicateWhenStillNotFound() {
            Auth0Exception duplicate = new Auth0Exception(HttpStatus.CONFLICT, "duplicado", "B0001");
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty(), Optional.empty());
            when(auth0Client.createUser(EMAIL)).thenThrow(duplicate);

            assertThatThrownBy(() -> service.provision(request())).isSameAs(duplicate);
        }

        @Test
        void shouldRethrowNonDuplicateAuth0Failure() {
            Auth0Exception error = new Auth0Exception(HttpStatus.BAD_GATEWAY, "fallo", "AUTH0_ERROR");
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL)).thenThrow(error);

            assertThatThrownBy(() -> service.provision(request())).isSameAs(error);
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void shouldAcceptRequestWithoutEmail() {
            when(repository.findByEmailIgnoreCase(isNull())).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(isNull())).thenReturn(Optional.empty());
            when(auth0Client.createUser(isNull())).thenReturn(new Auth0User(AUTH0_ID, null));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            UserResponse r = service.provision(new CreateUserRequest(null, NOMBRES, APELLIDOS, TELEFONO));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.email()).isNull();
            assertThat(r.nombres()).isEqualTo(NOMBRES);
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

        @Test
        void shouldRejectNullPhone() {
            assertThatThrownBy(() -> service.createStaffUser(
                    new CreateUserRequest(EMAIL, NOMBRES, APELLIDOS, null)))
                    .isInstanceOf(IllegalArgumentException.class);
            verify(auth0Client, never()).createUser(any(), any(), any());
        }

        @Test
        void shouldCompleteJitUserAndReportCreated() {
            Usuario jitUser = Usuario.ofAuthenticatedSubject(AUTH0_ID);
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.of(auth0User()));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(jitUser));

            UserResponse r = service.createStaffUser(request());

            assertThat(r.created()).isTrue();
            assertThat(r.email()).isEqualTo(EMAIL);
            assertThat(r.nombres()).isEqualTo(NOMBRES);
            assertThat(r.apellidos()).isEqualTo(APELLIDOS);
        }

        @Test
        void shouldReturnExistingBySubjectWithoutRewritingProfile() {
            Usuario yaRegistrado = usuarioActivo();
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.of(auth0User()));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(yaRegistrado));

            UserResponse r = service.createStaffUser(request());

            assertThat(r.publicId()).isEqualTo(yaRegistrado.getPublicId());
            assertThat(r.created()).isTrue();
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void shouldUseApellidosWhenNombresIsNull() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, APELLIDOS, TELEFONO)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            service.createStaffUser(new CreateUserRequest(EMAIL, null, APELLIDOS, TELEFONO));

            verify(auth0Client).createUser(EMAIL, APELLIDOS, TELEFONO);
        }

        @Test
        void shouldUseApellidosWhenNombresIsBlank() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, APELLIDOS, TELEFONO)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            service.createStaffUser(new CreateUserRequest(EMAIL, "   ", APELLIDOS, TELEFONO));

            verify(auth0Client).createUser(EMAIL, APELLIDOS, TELEFONO);
        }

        @Test
        void shouldUseNombresWhenApellidosIsNull() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, NOMBRES, TELEFONO)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            service.createStaffUser(new CreateUserRequest(EMAIL, NOMBRES, null, TELEFONO));

            verify(auth0Client).createUser(EMAIL, NOMBRES, TELEFONO);
        }

        @Test
        void shouldReturnWinnerFoundBySubjectAfterStaffConflict() {
            Usuario winner = usuarioActivo();
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, NOMBRES + " " + APELLIDOS, TELEFONO)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty(), Optional.of(winner));
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicado"));

            UserResponse r = service.createStaffUser(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.publicId()).isEqualTo(winner.getPublicId());
            assertThat(r.created()).isFalse();
        }

        @Test
        void shouldReturnWinnerFoundByEmailAfterStaffConflict() {
            Usuario winner = usuarioActivo();
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty(), Optional.of(winner));
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, NOMBRES + " " + APELLIDOS, TELEFONO)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty(), Optional.empty());
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicado"));

            UserResponse r = service.createStaffUser(request());

            assertThat(r.publicId()).isEqualTo(winner.getPublicId());
            assertThat(r.created()).isFalse();
        }

        @Test
        void shouldRecoverFromAuth0DuplicateWhenCreatingStaff() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty(), Optional.of(auth0User()));
            when(auth0Client.createUser(EMAIL, NOMBRES + " " + APELLIDOS, TELEFONO))
                    .thenThrow(new Auth0Exception(HttpStatus.CONFLICT, "duplicado", "B0001"));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            UserResponse r = service.createStaffUser(request());

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            verify(repository).saveAndFlush(any());
        }

        @Test
        void shouldRethrowNonDuplicateAuth0FailureWhenCreatingStaff() {
            Auth0Exception error = new Auth0Exception(
                    HttpStatus.SERVICE_UNAVAILABLE, "Auth0 no disponible", "AUTH0_UNAVAILABLE");
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, NOMBRES + " " + APELLIDOS, TELEFONO)).thenThrow(error);

            assertThatThrownBy(() -> service.createStaffUser(request())).isSameAs(error);
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void shouldFailWhenNoWinnerExistsAfterStaffConflict() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty(), Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, NOMBRES + " " + APELLIDOS, TELEFONO)).thenReturn(auth0User());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty(), Optional.empty());
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicado"));

            assertThatThrownBy(() -> service.createStaffUser(request()))
                    .isInstanceOf(ExternalServiceException.class)
                    .satisfies(e -> assertThat(((ExternalServiceException) e).getStatus())
                            .isEqualTo(HttpStatus.BAD_GATEWAY));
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

            service.deactivate("auth0|otro-actor", AUTH0_ID);

            assertThat(target.isActivo()).isFalse();
            verify(auth0Client).setBlocked(AUTH0_ID, true);
        }

        @Test
        @DisplayName("el actor no puede desactivarse a sí mismo → 409 sin tocar Auth0 ni la BD")
        void autodesactivacion409() {
            Usuario target = usuarioActivo();

            assertThatThrownBy(() -> service.deactivate(AUTH0_ID, AUTH0_ID))
                    .isInstanceOf(SelfDeactivationException.class)
                    .satisfies(e -> assertThat(((SelfDeactivationException) e).getStatus())
                            .isEqualTo(HttpStatus.CONFLICT));

            assertThat(target.isActivo()).isTrue();
            verify(auth0Client, never()).setBlocked(any(), anyBoolean());
            verify(repository, never()).saveAndFlush(target);
        }

        @Test
        @DisplayName("la guardia de autodesactivación compara con el objetivo, no con prefijos similares")
        void puedeDesactivarAOtroConSubjectSimilar() {
            String targetId = "auth0|abc123-diferente";
            Usuario target = Usuario.of(targetId, EMAIL, NOMBRES, APELLIDOS, TELEFONO);
            when(repository.findByAuth0Subject(targetId)).thenReturn(Optional.of(target));

            service.deactivate(AUTH0_ID, targetId);

            assertThat(target.isActivo()).isFalse();
            verify(auth0Client).setBlocked(targetId, true);
        }

        @Test
        @DisplayName("usuario inexistente → 404")
        void inexistente404() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.get(AUTH0_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void shouldNotDeactivateInactiveUser() {
            Usuario inactive = usuarioActivo();
            inactive.setActivo(false);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(inactive));

            assertThatThrownBy(() -> service.deactivate("auth0|otro-actor", AUTH0_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(auth0Client, never()).setBlocked(any(), anyBoolean());
        }

        @Test
        void shouldReportBadGatewayWhenLocalDeactivationFails() {
            Usuario target = usuarioActivo();
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(target));
            when(repository.saveAndFlush(any())).thenThrow(new DataAccessResourceFailureException("db caída"));

            assertThatThrownBy(() -> service.deactivate("auth0|otro-actor", AUTH0_ID))
                    .isInstanceOf(ExternalServiceException.class)
                    .satisfies(e -> assertThat(((ExternalServiceException) e).getStatus())
                            .isEqualTo(HttpStatus.BAD_GATEWAY));
            verify(auth0Client).setBlocked(AUTH0_ID, true);
        }

        @Test
        void shouldNotReturnInactiveUser() {
            Usuario inactive = usuarioActivo();
            inactive.setActivo(false);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(inactive));

            assertThatThrownBy(() -> service.get(AUTH0_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void shouldListOnlyActiveUsers() {
            Usuario segundo = Usuario.of("auth0|def456", "segundo@example.com", NOMBRES, APELLIDOS, TELEFONO);
            when(repository.findAllByActivoTrue()).thenReturn(List.of(usuarioActivo(), segundo));

            List<UserResponse> result = service.list(null);

            assertThat(result).hasSize(2);
            assertThat(result).extracting(UserResponse::userId).containsExactly(AUTH0_ID, "auth0|def456");
            verify(repository).findAllByActivoTrue();
        }

        @Test
        void shouldListOnlyInactiveUsersWhenEstadoInactivos() {
            Usuario inactive = usuarioActivo();
            inactive.setActivo(false);
            when(repository.findAllByActivoFalse()).thenReturn(List.of(inactive));

            List<UserResponse> result = service.list("inactivos");

            assertThat(result).hasSize(1);
            assertThat(result.get(0).userId()).isEqualTo(AUTH0_ID);
            assertThat(result.get(0).activo()).isFalse();
            verify(repository).findAllByActivoFalse();
            verify(repository, never()).findAllByActivoTrue();
        }

        @Test
        void shouldListAllUsersWhenEstadoTodos() {
            when(repository.findAll()).thenReturn(List.of(usuarioActivo()));

            List<UserResponse> result = service.list("todos");

            assertThat(result).hasSize(1);
            verify(repository).findAll();
        }

        @Test
        void shouldRejectUnknownEstadoFilter() {
            assertThatThrownBy(() -> service.list("eliminados"))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(e -> assertThat(((BadRequestException) e).getStatus())
                            .isEqualTo(HttpStatus.BAD_REQUEST));
            verify(repository, never()).findAllByActivoTrue();
            verify(repository, never()).findAllByActivoFalse();
        }

        @Test
        void shouldNotMirrorProfileWhenOnlyEmailIsPresent() {
            Usuario soloEmail = Usuario.of(AUTH0_ID, EMAIL, null, null, null);
            when(repository.findByPublicId(soloEmail.getPublicId())).thenReturn(Optional.of(soloEmail));

            UserResponse r = service.getByPublicId(soloEmail.getPublicId());

            assertThat(r.email()).isEqualTo(EMAIL);
            assertThat(r.nombres()).isNull();
            verify(auth0Client, never()).findUserBySubject(any());
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void shouldIgnoreProfileMirrorFailureOnGetByPublicId() {
            Usuario sinPerfil = Usuario.of(AUTH0_ID, null, null, null, null);
            when(repository.findByPublicId(sinPerfil.getPublicId())).thenReturn(Optional.of(sinPerfil));
            when(auth0Client.findUserBySubject(AUTH0_ID))
                    .thenThrow(new Auth0Exception(HttpStatus.SERVICE_UNAVAILABLE, "boom", "AUTH0_UNAVAILABLE"));

            UserResponse r = service.getByPublicId(sinPerfil.getPublicId());

            assertThat(r.nombres()).isNull();
            assertThat(r.email()).isNull();
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void shouldReturnNotFoundForMissingPublicId() {
            UUID random = UUID.randomUUID();
            when(repository.findByPublicId(random)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getByPublicId(random))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void shouldReturnNotFoundForInactivePublicId() {
            Usuario inactive = usuarioActivo();
            inactive.setActivo(false);
            when(repository.findByPublicId(inactive.getPublicId())).thenReturn(Optional.of(inactive));

            assertThatThrownBy(() -> service.getByPublicId(inactive.getPublicId()))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("Reactivación de cuentas desactivadas")
    class Reactivate {

        @Test
        @DisplayName("desbloquea en Auth0 y luego marca activo=true (inverso de HU-006)")
        void reactivaAuth0ThenDb() {
            Usuario inactive = usuarioActivo();
            inactive.setActivo(false);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(inactive));

            UserResponse r = service.reactivate(AUTH0_ID);

            assertThat(r.activo()).isTrue();
            verify(auth0Client).setBlocked(AUTH0_ID, false);
        }

        @Test
        @DisplayName("espejo ya activo → Auth0 se desbloquea igual (Auth0 es la fuente de verdad)")
        void convergenciaConEspejoYaActivo() {
            Usuario target = usuarioActivo();
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(target));

            UserResponse r = service.reactivate(AUTH0_ID);

            assertThat(r.activo()).isTrue();
            verify(auth0Client).setBlocked(AUTH0_ID, false);
        }

        @Test
        @DisplayName("502 idempotente: espejo activo tras fallo previo NO salta el desbloqueo")
        void espejoDesfasadoConAuth0BloqueadoSeCorrige() {
            // Escenario del 502 de HU-006 al reactivar: Auth0 quedó bloqueado pero la
            // escritura local nunca se aplicó. El espejo activo no debe impostarse
            // como verdad: el desbloqueo corre igual.
            Usuario espejoActivo = usuarioActivo(); // activo=true pero Auth0 aún blocked=true
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(espejoActivo));

            UserResponse r = service.reactivate(AUTH0_ID);

            verify(auth0Client).setBlocked(AUTH0_ID, false);
            assertThat(r.activo()).isTrue();
        }

        @Test
        @DisplayName("usuario inexistente → 404 sin tocar Auth0")
        void inexistente404() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.reactivate(AUTH0_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(auth0Client, never()).setBlocked(any(), anyBoolean());
        }

        @Test
        void shouldReportBadGatewayWhenLocalReactivateFails() {
            Usuario inactive = usuarioActivo();
            inactive.setActivo(false);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(inactive));
            when(repository.saveAndFlush(any())).thenThrow(new DataAccessResourceFailureException("db caída"));

            assertThatThrownBy(() -> service.reactivate(AUTH0_ID))
                    .isInstanceOf(ExternalServiceException.class)
                    .satisfies(e -> assertThat(((ExternalServiceException) e).getStatus())
                            .isEqualTo(HttpStatus.BAD_GATEWAY));
            verify(auth0Client).setBlocked(AUTH0_ID, false);
        }
    }

    @Nested
    @DisplayName("Promoción de rol global")
    class PromoteRole {

        @Test
        void shouldRejectBlankUserId() {
            assertThatThrownBy(() -> service.promoteRole("   ", "RESIDENT"))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> service.promoteRole(null, "ADMIN"))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(auth0Client, never()).assignUserRole(any(), any());
        }

        @Test
        void shouldRejectNullRole() {
            assertThatThrownBy(() -> service.promoteRole(AUTH0_ID, null))
                    .isInstanceOf(IllegalArgumentException.class);
            verify(auth0Client, never()).assignUserRole(any(), any());
        }

        @Test
        void shouldRejectUnknownUser() {
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.promoteRole(AUTH0_ID, "RESIDENT"))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(auth0Client, never()).assignUserRole(any(), any());
        }

        @Test
        void shouldRejectInactiveUser() {
            Usuario inactive = usuarioActivo();
            inactive.setActivo(false);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(inactive));

            assertThatThrownBy(() -> service.promoteRole(AUTH0_ID, "GUARD"))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(auth0Client, never()).assignUserRole(any(), any());
        }

        @Test
        void shouldRethrowAuth0Failure() {
            Usuario active = usuarioActivo();
            Auth0Exception error = new Auth0Exception(HttpStatus.BAD_GATEWAY, "boom", "AUTH0_ERROR");
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(active));
            doThrow(error).when(auth0Client).assignUserRole(AUTH0_ID, "ADMIN");

            assertThatThrownBy(() -> service.promoteRole(AUTH0_ID, "ADMIN")).isSameAs(error);
        }

        @Test
        void shouldSanitizeCrlfInPromoteRoleLogs() {
            String maliciousId = "auth0|u1\r\nINFO forjado";
            when(repository.findByAuth0Subject(maliciousId)).thenReturn(Optional.of(usuarioActivo()));

            Logger logger = (Logger) LoggerFactory.getLogger(UserService.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            try {
                service.promoteRole(maliciousId, "RESIDENT");
                doThrow(new Auth0Exception(HttpStatus.BAD_GATEWAY, "boom\r\nINFO forjado", "AUTH0_ERROR"))
                        .when(auth0Client).assignUserRole(maliciousId, "ADMIN");
                assertThatThrownBy(() -> service.promoteRole(maliciousId, "ADMIN"))
                        .isInstanceOf(Auth0Exception.class);
            } finally {
                logger.detachAppender(appender);
            }

            assertThat(appender.list).isNotEmpty().allSatisfy(event -> {
                String message = event.getFormattedMessage();
                assertThat(message).doesNotContain("\r", "\n");
                assertThat(message).contains("auth0|u1__INFO forjado");
            });
        }
    }

    @Nested
    @DisplayName("createPasswordChangeTicket")
    class CreatePasswordChangeTicketTests {

        private Jwt mockJwt(String subject, Instant authTime) {
            Jwt jwt = mock(Jwt.class);
            lenient().when(jwt.getSubject()).thenReturn(subject);
            if (authTime != null) {
                lenient().when(jwt.getClaim("https://urbanguard.com/auth_time")).thenReturn(authTime);
            }
            return jwt;
        }

        @Test
        @DisplayName("Regla 1: usuario no encontrado en base local → 403")
        void rechazaSiUsuarioNoExisteEnBdLocal() {
            Jwt jwt = mockJwt(AUTH0_ID, Instant.now());
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createPasswordChangeTicket(jwt))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessageContaining("Usuario no encontrado o inactivo");
            verify(auth0Client, never()).createPasswordChangeTicket(any());
        }

        @Test
        @DisplayName("Regla 1: usuario inactivo en base local → 403")
        void rechazaSiUsuarioEstaInactivo() {
            Jwt jwt = mockJwt(AUTH0_ID, Instant.now());
            Usuario inactivo = usuarioActivo();
            inactivo.setActivo(false);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(inactivo));

            assertThatThrownBy(() -> service.createPasswordChangeTicket(jwt))
                    .isInstanceOf(AccountDisabledException.class)
                    .hasMessage(AccountDisabledException.DEFAULT_MESSAGE);
            verify(auth0Client, never()).createPasswordChangeTicket(any());
        }

        @Test
        @DisplayName("Regla 2: token M2M (sub termina en @clients) → 403")
        void rechazaTokenM2M() {
            String m2mSub = "my-service-client@clients";
            Jwt jwt = mockJwt(m2mSub, Instant.now());
            Usuario user = Usuario.of(m2mSub, "m2m@example.com", "M2M", "Client", "+573000000000");
            when(repository.findByAuth0Subject(m2mSub)).thenReturn(Optional.of(user));

            assertThatThrownBy(() -> service.createPasswordChangeTicket(jwt))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessageContaining("máquina a máquina");
            verify(auth0Client, never()).createPasswordChangeTicket(any());
        }

        @Test
        @DisplayName("Regla 3: sub no comienza con auth0| (proveedor social/federado) → 422")
        void rechazaSubjectFederadoOSocial() {
            String socialSub = "google-oauth2|123456789";
            Jwt jwt = mockJwt(socialSub, Instant.now());
            Usuario user = Usuario.of(socialSub, "google@example.com", "Google", "User", "+573000000000");
            when(repository.findByAuth0Subject(socialSub)).thenReturn(Optional.of(user));

            assertThatThrownBy(() -> service.createPasswordChangeTicket(jwt))
                    .isInstanceOf(PasswordChangeNotAllowedException.class)
                    .hasMessageContaining("cuentas nativas de usuario y contraseña");
            verify(auth0Client, never()).createPasswordChangeTicket(any());
        }

        @Test
        @DisplayName("Regla 4: auth_time ausente → 401 REAUTH_REQUIRED")
        void rechazaSiAuthTimeAusente() {
            Jwt jwt = mockJwt(AUTH0_ID, null);
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(usuarioActivo()));

            assertThatThrownBy(() -> service.createPasswordChangeTicket(jwt))
                    .isInstanceOf(ReauthenticationRequiredException.class)
                    .hasMessage("REAUTH_REQUIRED");
            verify(auth0Client, never()).createPasswordChangeTicket(any());
        }

        @Test
        @DisplayName("Regla 4: auth_time mayor a 5 minutos (300 s) → 401 REAUTH_REQUIRED")
        void rechazaSiAuthTimeEsMayorA300Segundos() {
            Jwt jwt = mockJwt(AUTH0_ID, Instant.now().minusSeconds(305));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(usuarioActivo()));

            assertThatThrownBy(() -> service.createPasswordChangeTicket(jwt))
                    .isInstanceOf(ReauthenticationRequiredException.class)
                    .hasMessage("REAUTH_REQUIRED");
            verify(auth0Client, never()).createPasswordChangeTicket(any());
        }

        @Test
        @DisplayName("Regla 5 (Caso feliz): usuario activo, no-M2M, auth0|, auth_time fresco → crea ticket")
        void creaTicketExitosamente() {
            Jwt jwt = mockJwt(AUTH0_ID, Instant.now().minusSeconds(60));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(usuarioActivo()));
            when(auth0Client.createPasswordChangeTicket(AUTH0_ID))
                    .thenReturn("https://test.domain/u/reset-password?ticket=sec123");

            String ticketUrl = service.createPasswordChangeTicket(jwt);

            assertThat(ticketUrl).isEqualTo("https://test.domain/u/reset-password?ticket=sec123");
            verify(auth0Client).createPasswordChangeTicket(AUTH0_ID);
        }

        @Test
        @DisplayName("Fallback: sin namespaced pero con auth_time estándar fresco → crea ticket")
        void creaTicketConAuthTimeEstandar() {
            Jwt jwt = mock(Jwt.class);
            lenient().when(jwt.getSubject()).thenReturn(AUTH0_ID);
            lenient().when(jwt.getClaim("auth_time")).thenReturn(Instant.now().minusSeconds(17));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(usuarioActivo()));
            when(auth0Client.createPasswordChangeTicket(AUTH0_ID))
                    .thenReturn("https://test.domain/u/reset-password?ticket=sec123");

            String ticketUrl = service.createPasswordChangeTicket(jwt);

            assertThat(ticketUrl).isEqualTo("https://test.domain/u/reset-password?ticket=sec123");
            verify(auth0Client).createPasswordChangeTicket(AUTH0_ID);
        }

        @Test
        @DisplayName("Fallback: auth_time estándar viejo (>300 s) → 401 REAUTH_REQUIRED")
        void rechazaSiAuthTimeEstandarEsViejo() {
            Jwt jwt = mock(Jwt.class);
            lenient().when(jwt.getSubject()).thenReturn(AUTH0_ID);
            lenient().when(jwt.getClaim("auth_time")).thenReturn(Instant.now().minusSeconds(600));
            when(repository.findByAuth0Subject(AUTH0_ID)).thenReturn(Optional.of(usuarioActivo()));

            assertThatThrownBy(() -> service.createPasswordChangeTicket(jwt))
                    .isInstanceOf(ReauthenticationRequiredException.class)
                    .hasMessage("REAUTH_REQUIRED");
            verify(auth0Client, never()).createPasswordChangeTicket(any());
        }
    }
}
