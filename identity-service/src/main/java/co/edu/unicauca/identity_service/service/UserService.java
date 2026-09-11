package co.edu.unicauca.identity_service.service;

import java.util.List;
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
import co.edu.unicauca.identity_service.mapper.UserMapper;
import co.edu.unicauca.identity_service.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Reglas de negocio de User Service. El controller NO contiene lógica: delega aquí.
 *
 * <p><strong>Consistencia Auth0 vs User Database (§19).</strong> Tanto editar
 * (HU-005) como desactivar (HU-006) requieren tocar Auth0 y la base local, porque
 * rol/conjunto se emiten como custom claims al JWT desde {@code app_metadata} y el
 * {@code blocked} de Auth0 decide si el usuario puede volver a autenticarse.
 *
 * <p>Estrategia adoptada — <strong>Auth0 primero, DB después</strong>:
 * <ol>
 *   <li>Validar el request (nada toca Auth0 todavía).</li>
 *   <li>Llamar a la Management API.</li>
 *   <li>Si falla → no se toca la DB y se responde error (nada que compensar).</li>
 *   <li>Si Ok → se escribe la DB local.</li>
 *   <li>Si la escritura local falla → el endpoint es <em>idempotente</em> (PUT fija
 *       un estado, no acumula) y se devuelve 502 indicando reintentar: en Auth0 ya
 *       está el estado correcto (no-op), y el segundo intento de escritura suele
 *       funcionar (fallas transitorias).</li>
 * </ol>
 * No se usa saga/outbox/eventos: no se justifica en el alcance del Sprint 1 (ver §19).
 *
 * <p><strong>Transacciones (§27).</strong> La llamada a Auth0 es una llamada HTTP:
 * no participa en una transacción JDBC; mantener una conexión abierta esperando
 * una respuesta de red sería malo y la transacción no cubriría a Auth0 de todos
 * modos. Por eso aquí no hay {@code @Transactional}: el trabajo aislado por
 * {@code JpaRepository} (cada operación de repo es transaccional) y la idempotencia
 * reemplazan una transacción distribuida que no aplicaría.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final String AUTH0_DUPLICATE_CODE = "B0001";

    private final UserRepository repository;
    private final Auth0Client auth0Client;

    public UserService(UserRepository repository, Auth0Client auth0Client) {
        this.repository = repository;
        this.auth0Client = auth0Client;
    }

    /**
     * Provisión tras aprobar una {@code SolicitudVinculacion} (HU-039, lado User
     * Service). Idempotente: reintentos/timeouts no crean cuentas duplicadas.
     * <ul>
     *   <li>Si ya existe localmente → respuesta del existente (reenvío).</li>
     *   <li>En Auth0: se busca por email antes de crear (nunca se duplica).</li>
     *   <li>Carrera B0001 (otro creó) → se recupera re-buscando y actualizando.</li>
     *   <li>Carrera local (UNIQUE email/user_id) → se recupera devolviendo el existente.</li>
     * </ul>
     */
    public UserResponse provision(CreateUserRequest request) {
        String email = normalize(request.email());

        Optional<Usuario> existingLocal = repository.findByEmailIgnoreCase(email);
        if (existingLocal.isPresent()) {
            log.info("Provisión repetida para email={} → devuelve usuario existente (idempotente)", email);
            return UserMapper.toResponse(existingLocal.get());
        }

        Auth0User auth0User = provisionInAuth0(email, request.rol(), request.conjuntoId());

        try {
            Usuario saved = repository.saveAndFlush(
                    Usuario.of(auth0User.userId(), email, request.rol(), request.conjuntoId()));
            log.info("Usuario {} provisionado (conjunto={}, rol={})", saved.getUserId(), saved.getConjuntoId(), saved.getRol());
            return UserMapper.toResponse(saved);
        } catch (DataIntegrityViolationException e) {
            // Carrera: otra request guardó el mismo email/user_id justo antes.
            Usuario winner = repository.findByEmailIgnoreCase(email)
                    .orElseThrow(() -> new ExternalServiceException(HttpStatus.BAD_GATEWAY,
                            "Usuario creado pero persistencia local incompleta; reintenta la misma petición", e));
            log.warn("Carrera idempotente de provisión: se devuelve el usuario ganador {}", winner.getUserId());
            return UserMapper.toResponse(winner);
        }
    }

    private Auth0User provisionInAuth0(String email, Rol rol, Long conjuntoId) {
        Optional<Auth0User> found = auth0Client.findUserByEmail(email);
        if (found.isPresent()) {
            auth0Client.updateAppMetadata(found.get().userId(), rol, conjuntoId);
            return found.get();
        }
        try {
            return auth0Client.createUser(email, rol, conjuntoId);
        } catch (Auth0Exception e) {
            if (AUTH0_DUPLICATE_CODE.equals(e.getCode())) {
                // Carrera en Auth0: otra instancia creó justo antes.
                Auth0User raced = auth0Client.findUserByEmail(email)
                        .orElseThrow(() -> e);
                auth0Client.updateAppMetadata(raced.userId(), rol, conjuntoId);
                return raced;
            }
            throw e;
        }
    }

    /** GET — consulta administrativa dentro del mismo conjunto (aislamiento §23). */
    public UserResponse get(Long actorConjuntoId, String targetUserId) {
        Usuario user = getActiveInConjunto(actorConjuntoId, targetUserId);
        return UserMapper.toResponse(user);
    }

    /** GET — listado de usuarios activos del conjunto del admin (filtro opcional por rol). */
    public List<UserResponse> list(Long actorConjuntoId, Rol rol) {
        List<Usuario> users = rol == null
                ? repository.findAllByConjuntoIdAndActivoTrue(actorConjuntoId)
                : repository.findAllByConjuntoIdAndRolAndActivoTrue(actorConjuntoId, rol);
        return users.stream().map(UserMapper::toResponse).toList();
    }

    /**
     * Edición (HU-005). Orden: validar → Auth0 → DB local (idempotente).
     */
    public UserResponse update(UpdateUserRequest request, Long actorConjuntoId, String targetUserId, boolean partial) {
        if (!partial && (request.rol() == null || request.conjuntoId() == null)) {
            throw new InvalidUserDataException("PUT requiere rol y conjuntoId (estado destino completo)");
        }

        Usuario target = getActiveInConjunto(actorConjuntoId, targetUserId);
        Rol newRol = request.rol() != null ? request.rol() : target.getRol();
        Long newConjuntoId = request.conjuntoId() != null ? request.conjuntoId() : target.getConjuntoId();

        if (request.rol() != null || request.conjuntoId() != null) {
            // 1 y 2: Auth0 primero. Si falla, no se toca la DB y no hay nada que compensar.
            auth0Client.updateAppMetadata(target.getUserId(), newRol, newConjuntoId);
        } else {
            log.info("PATCH sin campos editables para {} (no-op)", targetUserId);
            return UserMapper.toResponse(target);
        }

        // 3: DB local. La escritura fija un estado destino → reintentar es seguro.
        try {
            target.setRol(newRol);
            target.setConjuntoId(newConjuntoId);
            Usuario saved = repository.saveAndFlush(target);
            log.info("Usuario {} actualizado (rol={}, conjunto={})", saved.getUserId(), saved.getRol(), saved.getConjuntoId());
            return UserMapper.toResponse(saved);
        } catch (DataAccessException e) {
            throw new ExternalServiceException(HttpStatus.BAD_GATEWAY,
                    "Auth0 ya quedó actualizado; reintenta la misma petición para completar la escritura local", e);
        }
    }

    /**
     * Desactivación de cuenta (HU-006, soft delete). Auth0 primero (bloquear
     * acceso), DB después ({@code activo=false}). El endpoint es idempotente.
     */
    public void deactivate(Long actorConjuntoId, String targetUserId) {
        Usuario target = getActiveInConjunto(actorConjuntoId, targetUserId);

        auth0Client.setBlocked(target.getUserId(), true);

        try {
            target.setActivo(false);
            repository.saveAndFlush(target);
            log.info("Usuario {} desactivado", target.getUserId());
        } catch (DataAccessException e) {
            throw new ExternalServiceException(HttpStatus.BAD_GATEWAY,
                    "Auth0 ya quedó bloqueado; reintenta la misma petición para completar la desactivación local", e);
        }
    }

    // ------------------------------------------------------------ helpers

    /**
     * Aislamiento por conjunto (§23): el actor (ADMIN del conjunto X) solo puede
     * operar sobre usuarios que pertenezcan a su mismo conjunto. El conjunto del
     * actor viene del JWT, no del cliente. Usuarios inactivos "no existen" (404).
     */
    private Usuario getActiveInConjunto(Long actorConjuntoId, String targetUserId) {
        Usuario user = repository.findByUserId(targetUserId)
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Usuario no encontrado o desactivado: " + targetUserId));
        if (!user.getConjuntoId().equals(actorConjuntoId)) {
            throw new AccessDeniedException("El usuario pertenece a otro conjunto");
        }
        return user;
    }

    private String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase();
    }
}