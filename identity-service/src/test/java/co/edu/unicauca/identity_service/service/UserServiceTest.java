package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client.Auth0User;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.UpdateUserRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.enums.Rol;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.ExternalServiceException;
import co.edu.unicauca.identity_service.exception.InvalidUserDataException;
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

/**
 * Unit tests de {@link UserService}. Auth0 SIEMPRE mockeado (§34): jamás llamadas
 * reales en tests. Enfocados en las reglas de negocio y el orden de la consistencia
 * Auth0-primero/DB-después (§19.2).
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
    private static final String AUTH0_ID = "auth0|abc123";
    private static final Long CONJUNTO = 10L;

    private static Usuario usuarioActivo(Long conjunto, Rol rol) {
        return Usuario.of(AUTH0_ID, EMAIL, rol, conjunto);
    }

    private static Auth0User auth0User() {
        return new Auth0User(AUTH0_ID, EMAIL, Map.of("rol", "RESIDENT", "conjunto_id", "10"));
    }

    @Nested
    @DisplayName("Provisión (HU-039, idempotencia)")
    class Provision {

        @Test
        @DisplayName("reenvío: si ya existe localmente, devuelve el existente sin tocar Auth0")
        void reenvioDevuelveExistente() {
            Usuario existente = usuarioActivo(CONJUNTO, Rol.RESIDENT);
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(existente));

            UserResponse r = service.provision(new CreateUserRequest(EMAIL, Rol.RESIDENT, CONJUNTO));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            verify(auth0Client, never()).findUserByEmail(any());
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("crea en Auth0 y guarda local (graba el user_id de Auth0)")
        void creaEnAuth0YGuardaLocal() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, Rol.RESIDENT, CONJUNTO)).thenReturn(auth0User());
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            UserResponse r = service.provision(new CreateUserRequest(EMAIL, Rol.RESIDENT, CONJUNTO));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            assertThat(r.rol()).isEqualTo(Rol.RESIDENT);
            verify(auth0Client).createUser(EMAIL, Rol.RESIDENT, CONJUNTO);
        }

        @Test
        @DisplayName("si la cuenta ya existe en Auth0, actualiza metadata y no duplica")
        void noDuplicaEnAuth0() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.of(auth0User()));

            UserResponse r = service.provision(new CreateUserRequest(EMAIL, Rol.GUARD, CONJUNTO));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            verify(auth0Client, never()).createUser(any(), any(), any());
            verify(auth0Client).updateAppMetadata(AUTH0_ID, Rol.GUARD, CONJUNTO);
        }

        @Test
        @DisplayName("Auth0 caído → 503 y nada se guarda localmente")
        void auth0CaidoNoTocaLocal() {
            when(repository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.findUserByEmail(EMAIL)).thenThrow(
                    new Auth0Exception(HttpStatus.SERVICE_UNAVAILABLE, "Auth0 no disponible", "AUTH0_UNAVAILABLE"));

            assertThatThrownBy(() -> service.provision(new CreateUserRequest(EMAIL, Rol.RESIDENT, CONJUNTO)))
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
            when(auth0Client.createUser(EMAIL, Rol.RESIDENT, CONJUNTO))
                    .thenThrow(new Auth0Exception(HttpStatus.CONFLICT, "duplicado", "B0001"));
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            UserResponse r = service.provision(new CreateUserRequest(EMAIL, Rol.RESIDENT, CONJUNTO));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
            verify(auth0Client).updateAppMetadata(AUTH0_ID, Rol.RESIDENT, CONJUNTO);
        }

        @Test
        @DisplayName("carrera local (UNIQUE email) → devuelve el ganador, no falla")
        void carreraLocalDevuelveGanador() {
            Usuario ganador = usuarioActivo(CONJUNTO, Rol.RESIDENT);
            when(repository.findByEmailIgnoreCase(EMAIL))
                    .thenReturn(Optional.empty())                       // primer check: no existe
                    .thenReturn(Optional.of(ganador));                  // tras la carrera: ya existe
            when(auth0Client.findUserByEmail(EMAIL)).thenReturn(Optional.empty());
            when(auth0Client.createUser(EMAIL, Rol.RESIDENT, CONJUNTO)).thenReturn(auth0User());
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicado"));

            UserResponse r = service.provision(new CreateUserRequest(EMAIL, Rol.RESIDENT, CONJUNTO));

            assertThat(r.userId()).isEqualTo(AUTH0_ID);
        }
    }

    @Nested
    @DisplayName("Edición (HU-005) y aislamiento por conjunto")
    class Update {

        @Test
        @DisplayName("PUT sin rol/conjuntoId es 422")
        void putExigeEstadoCompleto() {
            assertThatThrownBy(() -> service.update(
                    new UpdateUserRequest(null, null), CONJUNTO, AUTH0_ID, false))
                    .isInstanceOf(InvalidUserDataException.class)
                    .hasMessageContaining("estado destino");
        }

        @Test
        @DisplayName("Auth0 primero, DB después; si Auth0 falla, la DB no se toca")
        void auth0PrimeroSiFallaNoTocaDb() {
            Usuario target = usuarioActivo(CONJUNTO, Rol.RESIDENT);
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(target));
            doThrow(new Auth0Exception(HttpStatus.BAD_GATEWAY, "boom", "X"))
                    .when(auth0Client).updateAppMetadata(eq(AUTH0_ID), any(), any());

            assertThatThrownBy(() -> service.update(
                    new UpdateUserRequest(Rol.ADMIN, CONJUNTO), CONJUNTO, AUTH0_ID, false))
                    .isInstanceOf(Auth0Exception.class);
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("si la escritura local falla tras Auth0 Ok → 502 pidiendo reintentar")
        void fallaLocalTrasAuth0OkEs502Reintentable() {
            Usuario target = usuarioActivo(CONJUNTO, Rol.RESIDENT);
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(target));
            when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("tx"));

            assertThatThrownBy(() -> service.update(
                    new UpdateUserRequest(Rol.ADMIN, CONJUNTO), CONJUNTO, AUTH0_ID, false))
                    .isInstanceOf(ExternalServiceException.class)
                    .satisfies(e -> assertThat(((ExternalServiceException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY))
                    .hasMessageContaining("reintenta");
            verify(auth0Client).updateAppMetadata(AUTH0_ID, Rol.ADMIN, CONJUNTO);
        }

        @Test
        @DisplayName("admin del conjunto 1 no puede editar a un usuario del conjunto 2")
        void noPermiteEditarUsuarioDeOtroConjunto() {
            Usuario target = usuarioActivo(99L, Rol.RESIDENT);
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(target));

            assertThatThrownBy(() -> service.update(
                    new UpdateUserRequest(Rol.GUARD, 99L), CONJUNTO, AUTH0_ID, false))
                    .isInstanceOf(AccessDeniedException.class);
            verify(auth0Client, never()).updateAppMetadata(any(), any(), any());
        }

        @Test
        @DisplayName("PATCH parcial aplica solo el campo presente y persiste")
        void patchParcial() {
            Usuario target = usuarioActivo(CONJUNTO, Rol.RESIDENT);
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(target));
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            UserResponse r = service.update(new UpdateUserRequest(Rol.GUARD, null),
                    CONJUNTO, AUTH0_ID, true);

            assertThat(r.rol()).isEqualTo(Rol.GUARD);
            assertThat(r.conjuntoId()).isEqualTo(CONJUNTO);
            verify(auth0Client).updateAppMetadata(AUTH0_ID, Rol.GUARD, CONJUNTO);
        }
    }

    @Nested
    @DisplayName("Desactivación (HU-006) y consultas")
    class DeactivateGet {

        @Test
        @DisplayName("bloquea en Auth0 y luego marca activo=false")
        void desactivaAuth0ThenDb() {
            Usuario target = usuarioActivo(CONJUNTO, Rol.RESIDENT);
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(target));
            when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            service.deactivate(CONJUNTO, AUTH0_ID);

            assertThat(target.isActivo()).isFalse();
            verify(auth0Client).setBlocked(AUTH0_ID, true);
        }

        @Test
        @DisplayName("usuario inexistente → 404")
        void inexistente404() {
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.get(CONJUNTO, AUTH0_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("usuario de otro conjunto → 403")
        void otroConjunto403() {
            when(repository.findByUserId(AUTH0_ID)).thenReturn(Optional.of(usuarioActivo(77L, Rol.RESIDENT)));

            assertThatThrownBy(() -> service.get(CONJUNTO, AUTH0_ID))
                    .isInstanceOf(AccessDeniedException.class);
        }
    }
}