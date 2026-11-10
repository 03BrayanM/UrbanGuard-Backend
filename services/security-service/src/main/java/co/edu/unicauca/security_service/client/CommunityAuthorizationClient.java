package co.edu.unicauca.security_service.client;

import co.edu.unicauca.security_service.exception.CheckpointApiException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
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
import org.springframework.core.ParameterizedTypeReference;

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
        if (unitId == null || recipientName == null || recipientName.isBlank()) {
            throw new CheckpointApiException(HttpStatus.BAD_REQUEST, "Selecciona un residente y su unidad");
        }
        try {
            List<CensusUnit> units = client.get()
                    .uri("/api/complexes/{complexId}/census?estado=activos", complexId)
                    .header(HttpHeaders.AUTHORIZATION, bearer)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            if (units == null) {
                throw new CheckpointApiException(
                        HttpStatus.BAD_GATEWAY, "Respuesta inválida al validar el residente");
            }
            boolean found = false;
            for (CensusUnit unit : units) {
                if (!unitId.equals(unit.id())) {
                    continue;
                }
                if (unit.residents() == null) {
                    throw new CheckpointApiException(
                            HttpStatus.BAD_GATEWAY, "Respuesta inválida al validar el residente");
                }
                found = unit.residents().stream()
                        .anyMatch(resident -> resident.active()
                                && recipientName.trim().equalsIgnoreCase(resident.fullName().trim())
                                && (residentId == null
                                        ? resident.ownerTenantId() != null
                                        : residentId.equals(resident.userId())));
                break;
            }
            if (!found) {
                throw new CheckpointApiException(
                        HttpStatus.BAD_REQUEST, "El residente ya no está activo en la unidad seleccionada");
            }
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 401) {
                throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
            }
            if (ex.getStatusCode().value() == 403) {
                throw new CheckpointApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
            }
            throw new CheckpointApiException(HttpStatus.BAD_GATEWAY, "No se pudo validar el residente");
        } catch (ResourceAccessException ex) {
            for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                    throw new CheckpointApiException(HttpStatus.GATEWAY_TIMEOUT, "Validación de residente agotó tiempo de espera");
                }
            }
            throw new CheckpointApiException(HttpStatus.SERVICE_UNAVAILABLE, "Validación de residente no disponible");
        } catch (RestClientException ex) {
            throw new CheckpointApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida al validar el residente");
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
    private record CensusUnit(UUID id, String identifier, List<CensusResident> residents) {}
    private record CensusResident(
            UUID userId, UUID ownerTenantId, UUID membershipId, String fullName, String type, boolean active) {}
}
