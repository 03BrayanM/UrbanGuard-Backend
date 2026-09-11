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
import co.edu.unicauca.identity_service.enums.Rol;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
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

    /** Respuesta mínima de Auth0 que le interesa al servicio. */
    public record Auth0User(String userId, String email, Map<String, Object> appMetadata) {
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
                        .queryParam("fields", "user_id,email,app_metadata")
                        .build())
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .exchange((req, res) -> parse(res, LIST)));
        return users.stream().findFirst().map(this::toAuth0User);
    }

    /**
     * Crea la cuenta en Auth0 con una contraseña temporal (generada y descartada,
     * jamás persistida) y los metadatos de rol/conjunto. El email llega verificado
     * porque la creación proviene de una aceptación administrativa.
     */
    public Auth0User createUser(String email, Rol rol, Long conjuntoId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("password", generateTemporaryPassword());
        body.put("connection", props.connection());
        body.put("email_verified", true);
        body.put("app_metadata", appMetadata(rol, conjuntoId));

        Map<String, Object> created = execute(() -> managementClient.post()
                .uri(uri("/api/v2/users"))
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((req, res) -> parse(res, OBJECT)));
        return new Auth0User(
                (String) created.get("user_id"),
                (String) created.getOrDefault("email", email),
                asMap(created.get("app_metadata")));
    }

    /** Actualiza rol/conjunto en {@code app_metadata} (Auth0 hace merge de primer nivel). */
    public void updateAppMetadata(String userId, Rol rol, Long conjuntoId) {
        execute(() -> managementClient.patch()
                .uri(uri("/api/v2/users/{userId}"), userId)
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("app_metadata", appMetadata(rol, conjuntoId)))
                .exchange((req, res) -> parse(res, OBJECT)));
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

    // ------------------------------------------------------------- helpers

    private String uri(String path) {
        return "https://" + props.domain() + path;
    }

    private Map<String, Object> appMetadata(Rol rol, Long conjuntoId) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("rol", rol.name());
        meta.put("conjunto_id", String.valueOf(conjuntoId));
        return meta;
    }

    private Auth0User toAuth0User(Map<String, Object> user) {
        return new Auth0User(
                (String) user.get("user_id"),
                (String) user.getOrDefault("email", ""),
                asMap(user.get("app_metadata")));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private String bearer() {
        return "Bearer " + getAccessToken();
    }

    private String getAccessToken() {
        CachedToken cached = cachedToken;
        if (cached != null && cached.expiresAt().isAfter(Instant.now().plus(TOKEN_REFRESH_MARGIN))) {
            return cached.accessToken();
        }
        synchronized (this) {
            cached = cachedToken;
            if (cached != null && cached.expiresAt().isAfter(Instant.now().plus(TOKEN_REFRESH_MARGIN))) {
                return cached.accessToken();
            }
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
        String message = "Auth0 devolvió un error en la Management API (status " + statusValue + ")";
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