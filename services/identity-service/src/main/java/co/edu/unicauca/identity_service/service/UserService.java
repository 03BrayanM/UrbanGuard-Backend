package co.edu.unicauca.identity_service.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client.Auth0User;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.config.ClaimsProperties;
import co.edu.unicauca.identity_service.exception.AccountDisabledException;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.BadRequestException;
import co.edu.unicauca.identity_service.exception.ExternalServiceException;
import co.edu.unicauca.identity_service.exception.InvalidAuthenticatedSubjectException;
import co.edu.unicauca.identity_service.exception.PasswordChangeNotAllowedException;
import co.edu.unicauca.identity_service.exception.ReauthenticationRequiredException;
import co.edu.unicauca.identity_service.exception.ResourceNotFoundException;
import co.edu.unicauca.identity_service.exception.SelfDeactivationException;
import co.edu.unicauca.identity_service.mapper.UserMapper;
import co.edu.unicauca.identity_service.repository.UserRepository;
import co.edu.unicauca.identity_service.security.Claims;
import co.edu.unicauca.identity_service.util.LogSanitizer;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * Reglas de negocio de Identity Service (usuario puro). El controller NO
 * contiene lógica: delega aquí.
 *
 * <p><strong>Contexto (usuario puro).</strong> Este servicio persiste solo la
 * cuenta (UUID interno y subject de Auth0), el email opcional y datos personales.
 * El {@code rol} y el {@code conjunto_id} NO se guardan aquí: community-service
 * es la fuente de verdad de membresías y roles residenciales. La autorización de
 * los endpoints administrativos es de plataforma —claim {@code staff} →
 * {@code ROLE_SUPERADMIN}, o scope M2M {@code write:users}/{@code read:users}—:
 * los roles de negocio (RESIDENT/GUARD/ADMIN) nunca autorizan en este servicio.
 *
 * <p><strong>Auth0 es la fuente de verdad del acceso; la base local es espejo.</strong>
 * Provisionar (HU-039), desactivar (HU-006) y reactivar tocan Auth0 primero y
 * actualizan la DB después <em>en la dirección del estado deseado</em>. El flag
 * {@code activo} es solo la última sincronización del espejo, nunca lo que decide
 * si el usuario puede entrar: Auth0 ({@code blocked}) lo gobierna. Por eso las
 * operaciones de escritura llaman a la Management API incluso cuando el espejo
 * ya aparenta el estado final (idempotencia por semántica de Auth0, no por
 * lectura local).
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
    private static final List<String> AUTH0_ROLES = List.of("RESIDENT", "GUARD", "ADMIN");

    private final UserRepository repository;
    private final Auth0Client auth0Client;
    private final ClaimsProperties claimsProperties;

    public UserService(UserRepository repository, Auth0Client auth0Client) {
        this(repository, auth0Client, new ClaimsProperties("https://urbanguard.com/rol", "https://urbanguard.com/staff", "https://urbanguard.com/auth_time"));
    }

    @Autowired
    public UserService(UserRepository repository, Auth0Client auth0Client, ClaimsProperties claimsProperties) {
        this.repository = repository;
        this.auth0Client = auth0Client;
        this.claimsProperties = claimsProperties;
    }

    /**
     * Emite un ticket de cambio de contraseña en Auth0 para el usuario autenticado.
     * Aplica validación estricta en orden:
     * 1. Usuario local activo (403 si no existe o inactivo).
     * 2. No token M2M (sub no debe terminar en @clients).
     * 3. sub con prefijo auth0| (422 si es federado/social).
     * 4. auth_time presente y <= 5 minutos de antigüedad (401 REAUTH_REQUIRED).
     * 5. Creación del ticket en Auth0 y retorno de su URL sin registrarla.
     */
    public String createPasswordChangeTicket(Jwt jwt) {
        String sub = jwt != null ? jwt.getSubject() : null;
        if (sub == null || sub.isBlank()) {
            throw new AccessDeniedException("Subject no autenticado");
        }

        // 1. Usuario local activo; si no, 403
        Usuario user = repository.findByAuth0Subject(sub)
                .orElseThrow(() -> new AccessDeniedException("Usuario no encontrado o inactivo"));
        if (!user.isActivo()) {
            throw new AccountDisabledException();
        }

        // 2. Token no M2M (sub termina en @clients)
        if (sub.endsWith("@clients")) {
            throw new AccessDeniedException("Operación no permitida para clientes máquina a máquina");
        }

        // 3. sub con prefijo auth0|; si no, 422
        if (!sub.startsWith("auth0|")) {
            throw new PasswordChangeNotAllowedException(
                    "El cambio de contraseña solo está disponible para cuentas nativas de usuario y contraseña");
        }

        // 4. auth_time presente y no más viejo de 5 minutos (300 s)
        Instant authTime = Claims.authTime(jwt, claimsProperties)
                .orElseThrow(() -> new ReauthenticationRequiredException("REAUTH_REQUIRED"));

        Duration age = Duration.between(authTime, Instant.now());
        if (age.getSeconds() > 300) {
            throw new ReauthenticationRequiredException("REAUTH_REQUIRED");
        }

        // 5. Crear el ticket (la URL es credencial temporal: no se registra ni se persiste)
        return auth0Client.createPasswordChangeTicket(sub);
    }

    /**
     * Resuelve la identidad interna exclusivamente desde un subject ya autenticado.
     *
     * <p><strong>Espejo de perfil (§A).</strong> Auth0 es la fuente del nombre que
     * el usuario capturó al registrarse. En el JIT se intenta (best-effort) leer el
     * perfil de Auth0 y rellenar {@code nombres}/{@code email} locales si están
     * vacíos; así el Home y las solicitudes de vinculación muestran datos reales.
     * Si Auth0 falla, el JIT sigue adelante sin romper el flujo.
     */
    public UUID resolveAuthenticatedSubject(String auth0Subject) {
        if (auth0Subject == null || auth0Subject.isBlank()) {
            throw new InvalidAuthenticatedSubjectException();
        }

        Optional<Usuario> existing = repository.findByAuth0Subject(auth0Subject);
        if (existing.isPresent()) {
            Usuario user = existing.get();
            if (!user.isActivo()) {
                throw new AccountDisabledException();
            }
            if (mirrorProfileIfMissing(user)) {
                repository.saveAndFlush(user);
            }
            return user.getPublicId();
        }

        try {
            Usuario user = Usuario.ofAuthenticatedSubject(auth0Subject);
            mirrorProfileIfMissing(user);
            return repository.saveAndFlush(user).getPublicId();
        } catch (DataIntegrityViolationException exception) {
            if (!isAuth0SubjectUniqueConflict(exception)) {
                throw exception;
            }
            return repository.findByAuth0Subject(auth0Subject)
                    .map(this::activePublicId)
                    .orElseThrow(() -> exception);
        }
    }

    /**
     * Rellena {@code nombres}/{@code email} desde el perfil de Auth0 cuando la
     * cuenta local aún no los tiene. Returns true si cambió algún campo (el
     * llamador decide persistir). Best-effort: si Auth0 no responde, no falla.
     */
    private boolean mirrorProfileIfMissing(Usuario user) {
        if (user.getNombres() != null || user.getEmail() != null) {
            return false;
        }
        try {
            var changed = new boolean[] { false };
            auth0Client.findUserBySubject(user.getAuth0Subject()).ifPresent(fromAuth0 -> {
                if (user.getNombres() == null && notBlank(fromAuth0.name())) {
                    user.setNombres(fromAuth0.name());
                    changed[0] = true;
                }
                if (user.getEmail() == null && notBlank(fromAuth0.email())) {
                    user.setEmail(fromAuth0.email());
                    changed[0] = true;
                }
            });
            return changed[0];
        } catch (RuntimeException exception) {
            log.warn("No se pudo espejar el perfil de Auth0 para subject={}: {}",
                    LogSanitizer.sanitize(user.getAuth0Subject()), LogSanitizer.sanitize(exception.getMessage()));
            return false;
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private UUID activePublicId(Usuario user) {
        if (!user.isActivo()) {
            throw new AccountDisabledException();
        }
        return user.getPublicId();
    }

    private boolean isAuth0SubjectUniqueConflict(DataIntegrityViolationException exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation) {
                return "users_user_id_key".equalsIgnoreCase(violation.getConstraintName());
            }
            cause = cause.getCause();
        }
        return false;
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
     * El {@code rol}/{@code conjunto_id} no se escriben en Auth0: los roles de
     * conjunto viven en las membresías de community-service y Auth0 solo conserva
     * la pertenencia a la organización.
     */
    public UserResponse provision(CreateUserRequest request) {
        String email = normalize(request.email());

        Optional<Usuario> existingLocal = repository.findByEmailIgnoreCase(email);
        if (existingLocal.isPresent()) {
            log.info("Provisión repetida para email={} → devuelve usuario existente (idempotente)",
                    LogSanitizer.sanitize(email));
            return UserMapper.toResponse(existingLocal.get());
        }

        Auth0User auth0User = provisionInAuth0(email);

        // Una llamada JIT anterior pudo crear esta identidad sin email. El POST
        // heredado completa ese registro, en vez de intentar duplicar el subject.
        Optional<Usuario> existingBySubject = repository.findByAuth0Subject(auth0User.userId());
        if (existingBySubject.isPresent()) {
            return completeProfileIfMissing(existingBySubject.get(), request, email);
        }

        try {
            Usuario saved = repository.saveAndFlush(
                    Usuario.of(auth0User.userId(), email, request.nombres(), request.apellidos(), request.telefono()));
            log.info("Usuario {} provisionado", LogSanitizer.sanitize(saved.getAuth0Subject()));
            return UserMapper.toResponse(saved);
        } catch (DataIntegrityViolationException e) {
            // Una carrera por subject solo puede recuperar esa misma identidad.
            Usuario winner = repository.findByAuth0Subject(auth0User.userId())
                    .orElseGet(() -> repository.findByEmailIgnoreCase(email)
                            .filter(u -> auth0User.userId().equals(u.getAuth0Subject()))
                            .orElseThrow(() -> new ExternalServiceException(HttpStatus.BAD_GATEWAY,
                                    "Usuario creado pero persistencia local incompleta; reintenta la misma petición", e)));
            log.warn("Carrera idempotente de provisión: se devuelve el usuario ganador {}",
                    LogSanitizer.sanitize(winner.getAuth0Subject()));
            return completeProfileIfMissing(winner, request, email);
        }
    }

    private UserResponse completeProfileIfMissing(Usuario user, CreateUserRequest request, String email) {
        if (user.getEmail() != null) {
            return UserMapper.toResponse(user);
        }
        user.setEmail(email);
        user.setNombres(request.nombres());
        user.setApellidos(request.apellidos());
        user.setTelefono(request.telefono());
        return UserMapper.toResponse(repository.saveAndFlush(user));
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
                return auth0Client.findUserByEmail(email)
                        .orElseThrow(() -> e);
            }
            throw e;
        }
    }

    private Auth0User provisionStaffInAuth0(String email, String nombreCompleto, String password) {
        Optional<Auth0User> found = auth0Client.findUserByEmail(email);
        if (found.isPresent()) {
            return found.get();
        }
        try {
            return auth0Client.createUser(email, nombreCompleto, password);
        } catch (Auth0Exception e) {
            if (AUTH0_DUPLICATE_CODE.equals(e.getCode())) {
                return auth0Client.findUserByEmail(email)
                        .orElseThrow(() -> e);
            }
            throw e;
        }
    }

    /**
     * Provisión de personal del conjunto (vigilante). Idempotente por email: si
     * la cuenta ya existe no toca Auth0 ni fija contraseña (multi-conjunto). Si
     * es nueva, crea en Auth0 con {@code name="nombres apellidos"} y
     * {@code password=telefono}. No se envía {@code username}: la conexión
     * funciona con {@code requires_username=false} y el email queda como
     * identificador de inicio de sesión.
     * {@code UserResponse.created} indica si se acaba de provisionar.
     */
    public UserResponse createStaffUser(CreateUserRequest request) {
        if (request.telefono() == null || request.telefono().isBlank()) {
            throw new IllegalArgumentException("telefono es obligatorio para personal del conjunto");
        }
        String email = normalize(request.email());

        Optional<Usuario> existingLocal = repository.findByEmailIgnoreCase(email);
        if (existingLocal.isPresent()) {
            return UserMapper.toResponse(existingLocal.get(), false);
        }

        Auth0User auth0User = provisionStaffInAuth0(email,
                nombreCompleto(request.nombres(), request.apellidos()), request.telefono());

        Optional<Usuario> existingBySubject = repository.findByAuth0Subject(auth0User.userId());
        if (existingBySubject.isPresent()) {
            UserResponse completed = completeProfileIfMissing(existingBySubject.get(), request, email);
            return new UserResponse(completed.publicId(), completed.userId(), completed.email(),
                    completed.nombres(), completed.apellidos(), completed.telefono(),
                    completed.activo(), completed.createdAt(), completed.updatedAt(), true);
        }

        try {
            Usuario saved = repository.saveAndFlush(
                    Usuario.of(auth0User.userId(), email, request.nombres(), request.apellidos(), request.telefono()));
            return UserMapper.toResponse(saved, true);
        } catch (DataIntegrityViolationException e) {
            Usuario winner = repository.findByAuth0Subject(auth0User.userId())
                    .orElseGet(() -> repository.findByEmailIgnoreCase(email)
                            .filter(u -> auth0User.userId().equals(u.getAuth0Subject()))
                            .orElseThrow(() -> new ExternalServiceException(HttpStatus.BAD_GATEWAY,
                                    "Usuario creado pero persistencia local incompleta; reintenta la misma petición", e)));
            return UserMapper.toResponse(winner, false);
        }
    }

    /**
     * Nombre visible de la persona, tal como lo muestra Auth0. Une lo que haya:
     * si {@code apellidos} falta o queda en blanco, devuelve solo {@code nombres}.
     */
    private static String nombreCompleto(String nombres, String apellidos) {
        String primero = nombres == null ? "" : nombres.trim();
        String segundo = apellidos == null ? "" : apellidos.trim();
        if (primero.isEmpty()) {
            return segundo;
        }
        return segundo.isEmpty() ? primero : primero + " " + segundo;
    }

    /** GET — consulta de usuario por userId (solo activos). */
    public UserResponse get(String targetUserId) {
        return UserMapper.toResponse(getActive(targetUserId));
    }

    /** GET — listado de usuarios por estado: activos (default), inactivos o todos. */
    public List<UserResponse> list(String estado) {
        switch (filtroEstado(estado)) {
            case "activos" -> {
                return repository.findAllByActivoTrue().stream().map(UserMapper::toResponse).toList();
            }
            case "inactivos" -> {
                return repository.findAllByActivoFalse().stream().map(UserMapper::toResponse).toList();
            }
            default -> {
                return repository.findAll().stream().map(UserMapper::toResponse).toList();
            }
        }
    }

    /** Normaliza y valida el filtro de estado del listado; valor no reconocido → 400. */
    private String filtroEstado(String estado) {
        String filtro = estado == null ? "activos" : estado.trim().toLowerCase();
        return switch (filtro) {
            case "activos", "inactivos", "todos" -> filtro;
            default -> throw new BadRequestException(
                    "Parámetro 'estado' inválido: valores permitidos son activos, inactivos o todos");
        };
    }

    /**
     * Desactivación de cuenta (HU-006, soft delete) por subject de Auth0. Superficie
     * de administración de plataforma: solo SUPERADMIN o M2M con {@code write:users}.
     * Auth0 primero (bloquear acceso), DB después ({@code activo=false}). El endpoint
     * es idempotente.
     *
     * <p><strong>Guardia anti-autodesactivación.</strong> El actor se compara con el
     * objetivo antes de tocar Auth0 o la BD: un superadministrador no puede
     * desactivar su propia cuenta (409). Dejar la plataforma sin administradores
     * por una operación accidental o malintencionada es una brecha intolerable.
     */
    public void deactivate(String actorSubject, String targetUserId) {
        if (actorSubject != null && actorSubject.equals(targetUserId)) {
            log.warn("Intento de auto-desactivación bloqueado para actor={}", LogSanitizer.sanitize(actorSubject));
            throw new SelfDeactivationException(
                    "No puedes desactivar tu propia cuenta; solicita a otro superadministrador que lo haga");
        }
        deactivateAccount(getActive(targetUserId));
    }

    /**
     * Reactivación de una cuenta desactivada (soft delete) por subject de Auth0.
     * Inverso de la desactivación: Auth0 primero (desbloquear con
     * {@code blocked=false}), DB después ({@code activo=true}). Busca sin filtrar
     * por {@code activo} (a diferencia de {@link #get}): el objetivo puede ser una
     * cuenta inactiva; inexistente → 404.
     *
     * <p><strong>Auth0 es la fuente de verdad; este servicio solo la refleja.</strong>
     * Por eso el desbloqueo en Auth0 <em>siempre</em> se ejecuta, aunque el espejo
     * local diga {@code activo=true}: si una desactivación previa fallara a mitad
     * del 502 idempotente (Auth0 bloqueado, espejo aún activo), cortocircuitar
     * contra la DB dejaría la cuenta bloqueada "para siempre" mientras el espejo
     * insiste en lo contrario. {@code setBlocked(false)} es idempotente en la
     * Management API: repetirlo sobre una cuenta desbloqueada es un no-op.
     */
    public UserResponse reactivate(String targetUserId) {
        Usuario target = repository.findByAuth0Subject(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + targetUserId));

        // Siempre Auth0 primero, en la dirección del estado deseado.
        auth0Client.setBlocked(targetUserId, false);

        if (target.isActivo()) {
            log.info("Reactivación convergente: Auth0 desbloqueado; el espejo local ya estaba activo");
            return UserMapper.toResponse(target);
        }

        try {
            target.setActivo(true);
            repository.saveAndFlush(target);
            log.info("Cuenta de usuario reactivada");
        } catch (DataAccessException e) {
            throw new ExternalServiceException(HttpStatus.BAD_GATEWAY,
                    "Auth0 ya quedó desbloqueado; reintenta la misma petición para completar la reactivación local", e);
        }
        return UserMapper.toResponse(target);
    }

    /**
     * Desactivación S2S por UUID interno. Es la compensación de las altas de
     * personal: no depende del rol global del administrador que originó la
     * operación, sino del secreto compartido del backend.
     */
    public void deactivateByPublicId(UUID publicId) {
        deactivateAccount(repository.findByPublicId(publicId)
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado")));
    }

    /** Auth0 primero (bloquear acceso), DB después ({@code activo=false}). */
    private void deactivateAccount(Usuario target) {
        auth0Client.setBlocked(target.getAuth0Subject(), true);

        try {
            target.setActivo(false);
            repository.saveAndFlush(target);
            log.info("Usuario {} desactivado", LogSanitizer.sanitize(target.getAuth0Subject()));
        } catch (DataAccessException e) {
            throw new ExternalServiceException(HttpStatus.BAD_GATEWAY,
                    "Auth0 ya quedó bloqueado; reintenta la misma petición para completar la desactivación local", e);
        }
    }

    /** Promueve una cuenta desde un servicio backend confiable y sincroniza Auth0. */
    public void promoteRole(String targetUserId, String role) {
        if (targetUserId == null || targetUserId.isBlank()) {
            throw new ResourceNotFoundException("Usuario no encontrado");
        }
        if (role == null || !AUTH0_ROLES.contains(role)) {
            throw new IllegalArgumentException("Rol inválido: " + role);
        }
        log.info("[PROMOTE-ROLE] Intentando promover rol global {} para usuario auth0Subject={}",
                LogSanitizer.sanitize(role), LogSanitizer.sanitize(targetUserId));
        getActive(targetUserId);
        try {
            auth0Client.assignUserRole(targetUserId, role);
            log.info("[PROMOTE-ROLE] Rol global {} asignado exitosamente a auth0Subject={}",
                    LogSanitizer.sanitize(role), LogSanitizer.sanitize(targetUserId));
        } catch (Exception e) {
            log.error("[PROMOTE-ROLE] Error al asignar rol global {} a auth0Subject={}: {}",
                    LogSanitizer.sanitize(role), LogSanitizer.sanitize(targetUserId),
                    LogSanitizer.sanitize(e.getMessage()), e);
            throw e;
        }
    }

    // ------------------------------------------------------------ helpers

    /** Usuarios inactivos "no existen" (404). */
    private Usuario getActive(String targetUserId) {
        return repository.findByAuth0Subject(targetUserId)
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Usuario no encontrado o desactivado: " + targetUserId));
    }

    public UserResponse getByPublicId(UUID publicId) {
        return repository.findByPublicId(publicId)
                .filter(Usuario::isActivo)
                .map(user -> {
                    // Auto-curado best-effort: si la cuenta local no tiene nombre/email
                    // (p. ej. cuentas autoregistradas antes del espejo), se rellena desde
                    // Auth0 para que las solicitudes de vinculación muestren datos reales.
                    if (mirrorProfileIfMissing(user)) {
                        repository.saveAndFlush(user);
                    }
                    return UserMapper.toResponse(user);
                })
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
    }

    private String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase();
    }
}
