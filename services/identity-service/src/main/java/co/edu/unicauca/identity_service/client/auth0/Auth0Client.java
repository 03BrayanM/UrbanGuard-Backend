package co.edu.unicauca.identity_service.client.auth0;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import co.edu.unicauca.identity_service.config.Auth0Properties;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Único consumidor de la Auth0 Management API de todo UrbanGuard (sección 16).
 *
 * <p>Elección de mecanismo (sección 17): <strong>RestClient</strong>, el cliente
 * HTTP declarativo de Spring. No se usa el SDK de Auth0: para el alcance (crear,
 * leer, actualizar, bloquear) bastan 4 llamadas REST, y traer un SDK completo es
 * dependencia innecesaria (regla de simplicidad §48). El token de gestión se
 * obtiene con <em>client credentials</em> y se cachea en memoria hasta expirar.
 *
 * <p>Los secrets ({@code client_secret}, access token) jamás se loguean ni se
 * devuelven al cliente.
 */
@Component
public class Auth0Client {

    private static final Logger log = LoggerFactory.getLogger(Auth0Client.class);
    private static final Duration TOKEN_REFRESH_MARGIN = Duration.ofSeconds(30);

    private final Auth0Properties props;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();

    private final RestClient managementClient;
    private final RestClient tokenClient;

    private volatile CachedToken cachedToken;

    private record CachedToken(String accessToken, Instant expiresAt) {
    }

    /**
     * Respuesta mínima de Auth0 que le interesa al servicio. Sin
     * {@code app_metadata}: el identity service no administra rol/conjunto.
     * {@code name} es el nombre que el usuario capturó al registrarse (se
     * espeja desde {@code user_metadata.name} o el atributo {@code name}).
     */
    public record Auth0User(String userId, String email, String name) {

        public Auth0User(String userId, String email) {
            this(userId, email, null);
        }
    }

    public Auth0Client(Auth0Properties props, ObjectMapper objectMapper, RestClient.Builder builder) {
        this.props = props;
        this.objectMapper = objectMapper;
        // HttpClient del JDK con timeouts explícitos: prevenir cuelgues que el
        // retry del API Gateway no podría detectar a tiempo (sección 41).
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(props.timeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(props.timeout());
        this.managementClient = builder.requestFactory(factory).build();
        this.tokenClient = builder.requestFactory(factory).build();
    }

    /**
     * Busca cuenta por email. Es la base de la idempotencia (sección 20): antes de
     * crear se consulta aquí para no duplicar cuentas en Auth0.
     */
    public Optional<Auth0User> findUserByEmail(String email) {
        List<Map<String, Object>> users = execute(() -> managementClient.get()
                .uri(builder -> builder.scheme("https").host(props.domain())
                        .path("/api/v2/users-by-email")
                        .queryParam("email", email)
                        .queryParam("fields", "user_id,email")
                        .build())
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .exchange((req, res) -> parse(res, LIST)));
        return users.stream().findFirst().map(this::toAuth0User);
    }

    /**
     * Crea la cuenta en Auth0 con una contraseña temporal (generada y descartada,
     * jamás persistida). El email llega verificado porque la creación proviene de
     * una aceptación administrativa. Usuario puro: NO se envía {@code app_metadata}
     * (rol/conjunto no se administran desde este servicio).
     */
    public Auth0User createUser(String email) {
        return createUser(email, null, null);
    }

    /**
     * Variante para personal del conjunto (vigilantes): nombre visible y password
     * explícitos. Si {@code password} es nulo/blanco se genera uno temporal
     * descartable (mismo comportamiento que {@link #createUser(String)}).
     * El nombre va al atributo raíz {@code name}: la conexión tiene
     * {@code requires_username=false}, así que Auth0 ignora el campo
     * {@code username} y el email queda como identificador de inicio de sesión.
     */
    public Auth0User createUser(String email, String nombreCompleto, String password) {
        String effectivePassword = (password != null && !password.isBlank())
                ? password
                : generateTemporaryPassword();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("password", effectivePassword);
        body.put("connection", props.connection());
        body.put("email_verified", true);
        if (nombreCompleto != null && !nombreCompleto.isBlank()) {
            body.put("name", nombreCompleto.trim());
        }

        Map<String, Object> created = execute(() -> managementClient.post()
                .uri(uri("/api/v2/users"))
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((req, res) -> parse(res, OBJECT)));
        return new Auth0User(
                (String) created.get("user_id"),
                (String) created.getOrDefault("email", email));
    }

    /**
     * Busca el perfil completo de un usuario por su {@code user_id} (subject).
     * Base del espejo JIT: cuando la cuenta local no tiene nombre/email, se
     * rellena desde aquí sin volver a pedírselos al cliente.
     */
    public Optional<Auth0User> findUserBySubject(String userId) {
        Map<String, Object> user = execute(() -> managementClient.get()
                .uri(builder -> builder.scheme("https").host(props.domain())
                        .path("/api/v2/users/{id}")
                        .queryParam("fields", "user_id,email,user_metadata")
                        .build(userId))
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .exchange((req, res) -> parse(res, OBJECT)));
        if (user.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(toAuth0User(user));
    }

    /** Bloquea (true) o desbloquea (false) el acceso del usuario en Auth0. */
    public void setBlocked(String userId, boolean blocked) {
        execute(() -> managementClient.patch()
                .uri(uri("/api/v2/users/{userId}"), userId)
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("blocked", blocked))
                .exchange((req, res) -> parse(res, OBJECT)));
    }

    /**
     * Asigna un rol global de UrbanGuard a una cuenta. Auth0 recibe IDs de rol;
     * el contrato interno usa los valores de dominio RESIDENT/GUARD/ADMIN.
     */
    public void assignUserRole(String userId, String role) {
        String roleId = roleId(role);
        execute(() -> managementClient.post()
                .uri(uri("/api/v2/users/{userId}/roles"), userId)
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("roles", List.of(roleId)))
                .exchange((req, res) -> parse(res, OBJECT)));
    }

    // ------------------------------------------- Auth0 Organizations

    /**
     * Crea una organización de Auth0 para un conjunto residencial. El {@code name}
     * es un slug único e inmutable en el tenant (convención {@code c_<uuid>}); el
     * {@code display_name} puede contener el nombre humano del conjunto. El
     * metadata {@code source=urbanguard} permite identificar y limpiar huérfanas.
     */
    public String createOrganization(String name, String displayName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("display_name", displayName);
        body.put("metadata", Map.of("source", "urbanguard"));

        Map<String, Object> created = execute(() -> managementClient.post()
                .uri(uri("/api/v2/organizations"))
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((req, res) -> parse(res, OBJECT)));
        Object id = created.get("id");
        if (!(id instanceof String organizationId) || organizationId.isBlank()) {
            throw new Auth0Exception(HttpStatus.BAD_GATEWAY,
                    "Auth0 no devolvió el id de la organización", "MISSING_ORGANIZATION_ID");
        }
        return organizationId;
    }

    private static final int ORG_PAGE_SIZE = 100;
    private static final int MAX_ORG_PAGES = 10;

    /**
     * Busca una organización por su {@code name} (slug). Es la base de la
     * idempotencia: si crear ya la creó (reintento), se reutiliza en vez de duplicar.
     *
     * <p>{@code q} y {@code fields} no son admitidos por este endpoint en el
     * tenant, así que se pagina ({@code page}/{@code per_page}) y se filtra en
     * memoria por {@code name}.
     */
    public Optional<String> findOrganizationIdByName(String name) {
        int page = 0;
        while (page < MAX_ORG_PAGES) {
            int currentPage = page;
            List<Map<String, Object>> organizations = execute(() -> managementClient.get()
                    .uri(builder -> builder.scheme("https").host(props.domain())
                            .path("/api/v2/organizations")
                            .queryParam("per_page", String.valueOf(ORG_PAGE_SIZE))
                            .queryParam("page", String.valueOf(currentPage))
                            .build())
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .exchange((req, res) -> parse(res, LIST)));
            Optional<String> match = organizations.stream()
                    .filter(org -> name.equals(org.get("name")))
                    .map(org -> (String) org.get("id"))
                    .filter(id -> id != null && !id.isBlank())
                    .findFirst();
            if (match.isPresent()) {
                return match;
            }
            if (organizations.size() < ORG_PAGE_SIZE) {
                break;
            }
            page++;
        }
        return Optional.empty();
    }

    /** Elimina la organización (compensación cuando falla la persistencia local). */
    public void deleteOrganization(String organizationId) {
        execute(() -> managementClient.delete()
                .uri(uri("/api/v2/organizations/{organizationId}"), organizationId)
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .exchange((req, res) -> parse(res, OBJECT)));
    }

    /**
     * Verifica si el usuario es miembro de la organización. Hasta 100 miembros por
     * página: suficiente para conjuntos reales del MVP (1-2 administradores).
     */
    public boolean isOrganizationMember(String organizationId, String userId) {
        for (int page = 0; ; page++) {
            int pageNumber = page;
            List<Map<String, Object>> members = execute(() -> managementClient.get()
                    .uri(builder -> builder.scheme("https").host(props.domain())
                            .path("/api/v2/organizations/{organizationId}/members")
                            .queryParam("per_page", "100")
                            .queryParam("page", pageNumber)
                            .build(organizationId))
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .exchange((req, res) -> parse(res, LIST)));
            boolean found = members.stream()
                    .filter(Map.class::isInstance)
                    .map(Map.class::cast)
                    .map(member -> member.get("user_id"))
                    .anyMatch(userId::equals);
            if (found) {
                return true;
            }
            if (members.size() < 100) {
                return false;
            }
        }
    }

    /** Agrega un usuario como miembro de la organización. */
    public void addOrganizationMember(String organizationId, String userId) {
        execute(() -> managementClient.post()
                .uri(uri("/api/v2/organizations/{organizationId}/members"), organizationId)
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("members", List.of(userId)))
                .exchange((req, res) -> parse(res, OBJECT)));
    }

    /**
     * Quita un usuario de una Organization Auth0 sin modificar su cuenta global.
     *
     * La Management API exige los ids en el BODY ({"members": [...]}) y el
     * endpoint responde 204 sin contenido. Enviarlos como query param —como en
     * las rutas GET— produce un rechazo de Auth0 (se mapea a 502), por eso aquí
     * el DELETE se construye con {@link HttpMethod#DELETE} explícito para poder
     * adjuntar cuerpo, algo {@code RestClient.delete()} no permite.
     */
    public void removeOrganizationMember(String organizationId, String userId) {
        execute(() -> managementClient.method(HttpMethod.DELETE)
                .uri(builder -> builder.scheme("https").host(props.domain())
                        .path("/api/v2/organizations/{organizationId}/members")
                        .build(organizationId))
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("members", List.of(userId)))
                .exchange((req, res) -> parse(res, OBJECT)));
    }

    /** Asigna un rol de organización (p. ej. ADMIN) a un miembro de la organización. */
    public void assignOrganizationRole(String organizationId, String userId, String roleId) {
        execute(() -> managementClient.post()
                .uri(uri("/api/v2/organizations/{organizationId}/members/{userId}/roles"),
                        organizationId, userId)
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("roles", List.of(roleId)))
                .exchange((req, res) -> parse(res, OBJECT)));
    }

    /**
     * Genera un ticket de cambio de contraseña en Auth0 para el usuario especificado.
     * La URL devuelta en el campo ticket es una credencial temporal sensible y NUNCA debe loguearse.
     */
    public String createPasswordChangeTicket(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId no puede estar vacío");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("user_id", userId);
        if (props.dbConnectionId() != null && !props.dbConnectionId().isBlank()) {
            body.put("connection_id", props.dbConnectionId());
        }
        long ttlSec = props.passwordChangeTtl() != null ? props.passwordChangeTtl().toSeconds() : 300;
        body.put("ttl_sec", ttlSec);
        if (props.passwordChangeResultUrl() != null && !props.passwordChangeResultUrl().isBlank()) {
            body.put("result_url", props.passwordChangeResultUrl());
        }
        body.put("mark_email_as_verified", false);

        Map<String, Object> response = execute(() -> managementClient.post()
                .uri(uri("/api/v2/tickets/password-change"))
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((req, res) -> parse(res, OBJECT)));

        Object ticketObj = response.get("ticket");
        if (ticketObj == null || ticketObj.toString().isBlank()) {
            throw new Auth0Exception(HttpStatus.BAD_GATEWAY,
                    "Auth0 no devolvió el ticket de cambio de contraseña", "MISSING_TICKET");
        }
        return ticketObj.toString();
    }

    /**
     * Solicita a Auth0 que envíe el correo de recuperación para la conexión Database.
     * Esta llamada usa el Client ID público de la aplicación y nunca obtiene un token M2M.
     */
    public void requestPasswordReset(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email no puede estar vacío");
        }
        if (props.passwordResetClientId() == null || props.passwordResetClientId().isBlank()
                || props.connection() == null || props.connection().isBlank()) {
            throw new Auth0Exception(HttpStatus.SERVICE_UNAVAILABLE,
                    "La recuperación de contraseña no está configurada", "PASSWORD_RESET_NOT_CONFIGURED");
        }

        Map<String, Object> body = Map.of(
                "client_id", props.passwordResetClientId(),
                "email", email.trim(),
                "connection", props.connection());

        execute(() -> managementClient.post()
                .uri(uri("/dbconnections/change_password"))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((req, res) -> {
                    if (!res.getStatusCode().is2xxSuccessful()) {
                        String responseBody = new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        throw toAuth0Exception(res.getStatusCode().value(), responseBody, "Auth0 devolvió un error");
                    }
                    return null;
                }));
    }

    // ------------------------------------------------------------- helpers

    private String uri(String path) {
        return "https://" + props.domain() + path;
    }

    private String roleId(String role) {
        String roleId = switch (role) {
            case "RESIDENT" -> props.residentRoleId();
            case "GUARD" -> props.guardRoleId();
            case "ADMIN" -> props.adminRoleId();
            default -> null;
        };
        if (roleId == null || roleId.isBlank()) {
            throw new Auth0Exception(HttpStatus.BAD_GATEWAY,
                    "El rol de Auth0 no está configurado", "MISSING_ROLE_ID");
        }
        return roleId;
    }

    private Auth0User toAuth0User(Map<String, Object> user) {
        String name = null;
        Object metadata = user.get("user_metadata");
        if (metadata instanceof Map<?, ?> map) {
            Object metaName = map.get("name");
            if (metaName != null) {
                name = metaName.toString();
            }
        }
        if (name == null || name.isBlank()) {
            Object profileName = user.get("name");
            if (profileName != null) {
                name = profileName.toString();
            }
        }
        return new Auth0User(
                (String) user.get("user_id"),
                (String) user.getOrDefault("email", ""),
                name);
    }

    private String bearer() {
        return "Bearer " + getAccessToken();
    }

    private String getAccessToken() {
        CachedToken cached = cachedToken;
        if (cached != null && cached.expiresAt().isAfter(Instant.now().plus(TOKEN_REFRESH_MARGIN))) {
            log.debug("Se reusa el token de gestion cacheado");
            return cached.accessToken();
        }
        synchronized (this) {
            cached = cachedToken;
            if (cached != null && cached.expiresAt().isAfter(Instant.now().plus(TOKEN_REFRESH_MARGIN))) {
                return cached.accessToken();
            }
            // INFO y no DEBUG a proposito: ocurre una vez por hora y es la unica
            // prueba de que el credencial M2M sigue siendo valido. Si un fallo viene
            // de aqui, la ausencia de esta linea significa que el token funcionaba.
            log.info("[AUTH0] Solicitando token de gestion (client_credentials)");
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("client_id", props.clientId());
            form.add("client_secret", props.clientSecret());
            form.add("audience", props.audience());

            Map<String, Object> tokenBody = execute(() -> tokenClient.post()
                    .uri(uri("/oauth/token"))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .exchange((req, res) -> parse(res, OBJECT)));

            String accessToken = (String) tokenBody.get("access_token");
            if (accessToken == null) {
                throw new Auth0Exception(HttpStatus.BAD_GATEWAY, "Auth0 no devolvió access_token", "MISSING_TOKEN");
            }
            long expiresIn = tokenBody.get("expires_in") instanceof Number n ? n.longValue() : 3600;
            this.cachedToken = new CachedToken(accessToken, Instant.now().plusSeconds(expiresIn));
            log.debug("Token de gestión renovado (expira en {}s)", expiresIn);
            return accessToken;
        }
    }

    /** Mapea errores de transporte (timeout, conn refused) a 503 y pasa los de negocio. */
    private <T> T execute(RestApiCall<T> call) {
        try {
            return call.doCall();
        } catch (Auth0Exception e) {
            throw e;
        } catch (RestClientException e) {
            throw new Auth0Exception(HttpStatus.SERVICE_UNAVAILABLE,
                    "Auth0 no disponible o timeout", "AUTH0_UNAVAILABLE", e);
        }
    }

    @FunctionalInterface
    private interface RestApiCall<T> {
        T doCall();
    }

    private static final boolean OBJECT = false;
    private static final boolean LIST = true;

    @SuppressWarnings("unchecked")
    private <T> T parse(ClientHttpResponse res, boolean isList) throws IOException {
        String body = new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8);
        if (!res.getStatusCode().is2xxSuccessful()) {
            throw toAuth0Exception(res.getStatusCode().value(), body);
        }
        if (body.isBlank()) {
            return (T) (isList ? List.of() : Map.of());
        }
        JsonNode node = objectMapper.readTree(body);
        return (T) (isList
                ? objectMapper.convertValue(node, List.class)
                : objectMapper.convertValue(node, Map.class));
    }

    private Auth0Exception toAuth0Exception(int statusValue, String body) {
        return toAuth0Exception(statusValue, body, "Auth0 devolvió un error en la Management API");
    }

    private Auth0Exception toAuth0Exception(int statusValue, String body, String operation) {
        String message = operation + " (status " + statusValue + ")";
        String code = null;
        try {
            JsonNode node = objectMapper.readTree(body);
            if (node.hasNonNull("message")) {
                message = node.get("message").asString();
            }
            if (node.hasNonNull("errorCode")) {
                code = node.get("errorCode").asString();
            } else if (node.hasNonNull("code")) {
                code = node.get("code").asString();
            }
        } catch (Exception ignored) {
            // Body no JSON: se conserva el mensaje genérico.
        }
        // El duplicado de usuario (B0001) es recuperable: carrera idempotente.
        return new Auth0Exception(Strings.B0001.equals(code) ? HttpStatus.CONFLICT : HttpStatus.BAD_GATEWAY,
                message, code);
    }

    private static final class Strings {
        static final String B0001 = "B0001";
    }

    private String generateTemporaryPassword() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#%";
        StringBuilder sb = new StringBuilder(20);
        for (int i = 0; i < 20; i++) {
            sb.append(chars.charAt(secureRandom.nextInt(chars.length())));
        }
        return sb.toString();
    }
}