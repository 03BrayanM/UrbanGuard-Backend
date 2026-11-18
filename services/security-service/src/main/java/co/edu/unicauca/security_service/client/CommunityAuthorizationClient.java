package co.edu.unicauca.security_service.client;

import co.edu.unicauca.security_service.exception.CheckpointApiException;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

@Component
public class CommunityAuthorizationClient {
    private final RestClient client;
    private final String key;

    public CommunityAuthorizationClient(@Value("${app.community.url:http://localhost:8082}") String url,
            @Value("${app.community.internal-key:}") String key) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
        this.key = key;
    }

    public UUID requireAdmin(UUID complexId, String bearer) {
        return requireRole(complexId, bearer, "ADMIN");
    }

    public UUID requireGuard(UUID complexId, String bearer) {
        return requireRole(complexId, bearer, "GUARD");
    }

    public void requireActiveResident(
            UUID complexId, String bearer, UUID unitId, UUID residentId, String recipientName) {
        if (unitId == null || residentId == null || recipientName == null || recipientName.isBlank()) {
            throw new CheckpointApiException(HttpStatus.BAD_REQUEST, "Selecciona un residente y su unidad");
        }
        if (key == null || key.isBlank()) {
            throw new CheckpointApiException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Validación de residente no disponible");
        }
        try {
            PackageRecipientAuthorization response = client.post()
                    .uri("/internal/complexes/{complexId}/package-recipient-authorizations", complexId)
                    .header(HttpHeaders.AUTHORIZATION, bearer)
                    .header("X-Internal-Key", key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("unitId", unitId, "residentId", residentId))
                    .retrieve()
                    .body(PackageRecipientAuthorization.class);
            if (response == null || response.authorized() == null) {
                throw new CheckpointApiException(
                        HttpStatus.SERVICE_UNAVAILABLE, "Validación de residente no disponible");
            }
            if (!response.authorized()) {
                throw new CheckpointApiException(HttpStatus.FORBIDDEN, "No se pudo validar el destinatario");
            }
        } catch (RestClientException ex) {
            throw new CheckpointApiException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Validación de residente no disponible");
        }
    }

    private UUID requireRole(UUID complexId, String bearer, String role) {
        if (key == null || key.isBlank()) throw new CheckpointApiException(HttpStatus.SERVICE_UNAVAILABLE, "Autorización no disponible");
        try {
            Authorization response = client.post()
                    .uri("/internal/complexes/{complexId}/membership-authorizations", complexId)
                    .header(HttpHeaders.AUTHORIZATION, bearer)
                    .header("X-Internal-Key", key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("requiredRole", role))
                    .retrieve().body(Authorization.class);
            if (response == null || response.actorUserId() == null || response.authorized() == null)
                throw new CheckpointApiException(HttpStatus.BAD_GATEWAY, "Autorización inválida");
            if (!response.authorized()) throw new CheckpointApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
            return response.actorUserId();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 401) throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
            throw new CheckpointApiException(HttpStatus.BAD_GATEWAY, "Autorización no disponible");
        } catch (ResourceAccessException ex) {
            for (Throwable cause = ex; cause != null; cause = cause.getCause())
                if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException)
                    throw new CheckpointApiException(HttpStatus.GATEWAY_TIMEOUT, "Autorización agotó tiempo de espera");
            throw new CheckpointApiException(HttpStatus.SERVICE_UNAVAILABLE, "Autorización no disponible");
        } catch (RestClientException ex) {
            throw new CheckpointApiException(HttpStatus.BAD_GATEWAY, "Autorización inválida");
        }
    }

    private record Authorization(UUID actorUserId, Boolean authorized) {}
    private record PackageRecipientAuthorization(Boolean authorized) {}
}
