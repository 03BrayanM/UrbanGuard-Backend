package co.edu.unicauca.security_service.client;

import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * Cliente S2S para resolver el perfil de un vigilante en identity-service.
 *
 * <p>Usa el endpoint interno por {@code publicId} (el UUID de dominio que viaja en
 * las membresías), autenticado con el secreto compartido del backend. El endpoint
 * público {@code GET /api/users/{userId}} no sirve para este caso: exige rol
 * SUPERADMIN o scope {@code read:users} y busca por subject de Auth0, no por UUID.
 */
@Component
public class IdentityGuardClient {
    private static final Logger log = LoggerFactory.getLogger(IdentityGuardClient.class);
    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final RestClient restClient;
    private final String internalKey;

    public IdentityGuardClient(
            @Value("${app.identity-service.base-url:${app.identity.url:${IDENTITY_SERVICE_BASE_URL:http://identity-service:8081}}}") String baseUrl,
            @Value("${app.identity-service.internal-key:${app.identity.internal-key:${INTERNAL_SHARED_SECRET:}}}") String internalKey) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.internalKey = internalKey;
    }

    public GuardProfile findById(UUID publicId) {
        if (publicId == null) {
            return null;
        }
        if (internalKey == null || internalKey.isBlank()) {
            log.warn("No se puede resolver el nombre del vigilante {}: falta app.identity-service.internal-key",
                    publicId);
            return null;
        }
        try {
            JsonNode node = restClient.get()
                    .uri("/api/users/internal/{publicId}", publicId)
                    .header(INTERNAL_KEY_HEADER, internalKey)
                    .retrieve()
                    .body(JsonNode.class);
            if (node == null) {
                return null;
            }
            String nombres = text(node, "nombres");
            String apellidos = text(node, "apellidos");
            String fullName = fullName(nombres, apellidos);
            if (fullName == null) {
                return null;
            }
            return new GuardProfile(nombres, apellidos, fullName, null, text(node, "email"));
        } catch (RestClientResponseException ex) {
            log.warn("No se pudo obtener el perfil del vigilante desde identity-service publicId={} status={}: {}",
                    publicId, ex.getStatusCode().value(), ex.getMessage());
            return null;
        } catch (Exception ex) {
            log.warn("No se pudo obtener el perfil del vigilante desde identity-service publicId={}: {}",
                    publicId, ex.getMessage());
            return null;
        }
    }

    private static String fullName(String nombres, String apellidos) {
        String primero = nombres == null ? "" : nombres.trim();
        String segundo = apellidos == null ? "" : apellidos.trim();
        String completo = (primero + " " + segundo).trim().replaceAll("\\s+", " ");
        return completo.isBlank() ? null : completo;
    }

    private static String text(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        if (!child.isString()) {
            return null;
        }
        String value = child.asText();
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record GuardProfile(String firstName, String lastName, String fullName, String documentNumber,
            String email) {
    }
}
