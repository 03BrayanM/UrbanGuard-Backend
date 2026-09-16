package co.edu.unicauca.identity_service.service;

import java.util.List;
import java.util.Optional;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client.Auth0User;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.UpdateUserRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.ExternalServiceException;
import co.edu.unicauca.identity_service.exception.ResourceNotFoundException;
import co.edu.unicauca.identity_service.mapper.UserMapper;
import co.edu.unicauca.identity_service.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * Reglas de negocio de Identity Service (usuario puro). El controller NO
 * contiene lógica: delega aquí.
 *
 * <p><strong>Contexto (usuario puro).</strong> Este servicio persiste solo la
 * cuenta (userId de Auth0), el email y datos personales. El {@code rol} y el
 * {@code conjunto_id} NO se guardan ni se administran aquí: viven en Auth0
 * (emisión de claims del JWT) y en los servicios de dominio que los consumen.
 *
 * <p><strong>Consistencia Auth0 vs User Database (§19).</strong> Provisionar
 * (HU-039) y desactivar (HU-006) tocan Auth0 y la base local. Estrategia —
 * <strong>Auth0 primero, DB después</strong>:
 * <ol>
 *   <li>Validar el request (nada toca Auth0 todavía).</li>
 *   <li>Llamar a la Management API.</li>
 *   <li>Si falla → no se toca la DB y se responde error (nada que compensar).</li>
 *   <li>Si Ok → se escribe la DB local.</li>
 *   <li>Si la escritura local falla → el endpoint es <em>idempotente</em> y se
 *       devuelve 502 indicando reintentar: en Auth0 ya está el estado correcto
 *       (no-op), y el segundo intento de escritura suele funcionar.</li>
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
     * Provisión tras aprobar una {@code SolicitudVinculacion} (HU-039, lado Identity
     * Service). Idempotente: reintentos/timeouts no crean cuentas duplicadas.
     * <ul>
     *   <li>Si ya existe localmente → respuesta del existente (reenvío).</li>
     *   <li>En Auth0: se busca por email antes de crear (nunca se duplica).</li>
     *   <li>Carrera B0001 (otro creó) → se recupera re-buscando.</li>
     *   <li>Carrera local (UNIQUE email/user_id) → se recupera devolviendo el existente.</li>
     * </ul>
     * El {@code rol}/{@code conjunto_id} no se escriben en Auth0: los claims los
     * gestiona Auth0 por separado (Actions/Rules o un flujo de dominio externo).
     */
    public UserResponse provision(CreateUserRequest request) {
        String email = normalize(request.email());

        Optional<Usuario> existingLocal = repository.findByEmailIgnoreCase(email);
        if (existingLocal.isPresent()) {
            log.info("Provisión repetida para email={} → devuelve usuario existente (idempotente)", email);
            return UserMapper.toResponse(existingLocal.get());
        }

        Auth0User auth0User = provisionInAuth0(email);

        try {
            Usuario saved = repository.saveAndFlush(
                    Usuario.of(auth0User.userId(), email, request.nombres(), request.apellidos(), request.telefono()));
            log.info("Usuario {} provisionado", saved.getUserId());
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

    private Auth0User provisionInAuth0(String email) {
        Optional<Auth0User> found = auth0Client.findUserByEmail(email);
        if (found.isPresent()) {
            return found.get();
        }
        try {
            return auth0Client.createUser(email);
        } catch (Auth0Exception e) {
            if (AUTH0_DUPLICATE_CODE.equals(e.getCode())) {
                // Carrera en Auth0: otra instancia creó justo antes.
                return auth0Client.findUserByEmail(email)
                        .orElseThrow(() -> e);
            }
            throw e;
        }
    }

    /** GET — consulta de usuario por userId (solo activos). */
    public UserResponse get(String targetUserId) {
        return UserMapper.toResponse(getActive(targetUserId));
    }

    /**
     * GET {@code /api/users/me} — Self-Healing via JIT Lazy Provisioning.
     * El {@code userId} SIEMPRE sale del {@code sub} del JWT validado localmente
     * (nunca de path/header/body controlados por el cliente).
     * <ul>
     *   <li>Si el registro existe → se devuelve el perfil existente.</li>
     *   <li>Si no existe → se crea (INSERT) con {@code sub} + {@code email} del
     *       JWT y nombres/apellidos/telefono en NULL, y se devuelve el perfil.</li>
     * </ul>
     * El INSERT es idempotente/concurrency-safe: dos requests casi simultáneas
     * del mismo usuario no duplican fila (UNIQUE {@code user_id}) ni devuelven 500;
     * la carrera se resuelve devolviendo el ganador tras {@code DataIntegrityViolationException}.
     */
    public UserResponse getMe(Jwt jwt) {
        String userId = jwt.getSubject();
        String email = jwt.getClaimAsString("email");

        Optional<Usuario> existing = repository.findByUserId(userId);
        if (existing.isPresent()) {
            log.info("GET /me: usuario existente {}", userId);
            return UserMapper.toResponse(existing.get());
        }

        try {
            Usuario created = repository.saveAndFlush(
                    Usuario.of(userId, email, null, null, null));
            log.info("GET /me: JIT provisioning creó el usuario {}", userId);
            return UserMapper.toResponse(created);
        } catch (DataIntegrityViolationException e) {
            // Carrera: otra request guardó el mismo user_id justo antes.
            Usuario winner = repository.findByUserId(userId)
                    .orElseThrow(() -> new ExternalServiceException(HttpStatus.BAD_GATEWAY,
                            "No se pudo persistir el perfil recién creado; reintenta la misma petición", e));
            log.warn("GET /me: carrera idempotente, se devuelve el usuario ganador {}", userId);
            return UserMapper.toResponse(winner);
        }
    }

    /**
     * PUT {@code /api/users/me} — actualización parcial del perfil propio.
     * Solo edita nombres/apellidos/telefono y SOLO los campos no nulos del body.
     * {@code email}, {@code userId}, {@code activo} y timestamps no son editables
     * desde este endpoint. El destinatario es SIEMPRE el {@code sub} del JWT.
     */
    public UserResponse updateMe(Jwt jwt, UpdateUserRequest request) {
        String userId = jwt.getSubject();
        Usuario user = getActive(userId);
        UserMapper.applyUpdate(user, request);
        Usuario saved = repository.saveAndFlush(user);
        log.info("PUT /me: perfil de {} actualizado", userId);
        return UserMapper.toResponse(saved);
    }

    /** GET — listado de usuarios activos. */
    public List<UserResponse> list() {
        return repository.findAllByActivoTrue().stream().map(UserMapper::toResponse).toList();
    }

    /**
     * Desactivación de cuenta (HU-006, soft delete). Auth0 primero (bloquear
     * acceso), DB después ({@code activo=false}). El endpoint es idempotente.
     */
    public void deactivate(String targetUserId) {
        Usuario target = getActive(targetUserId);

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

    /** Usuarios inactivos "no existen" (404). */
    private Usuario getActive(String targetUserId) {
        return repository.findByUserId(targetUserId)
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Usuario no encontrado o desactivado: " + targetUserId));
    }

    private String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase();
    }
}