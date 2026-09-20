package co.edu.unicauca.community_service.client;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.community_service.exception.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class IdentityClient {

    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final RestClient client;
    private final String internalKey;

    @Autowired
    public IdentityClient(@Qualifier("identityRestClient") RestClient client,
            @Value("${app.identity.internal-key:}") String internalKey) {
        this.client = client;
        this.internalKey = internalKey == null ? "" : internalKey;
    }

    IdentityClient(RestClient client) {
        this(client, "");
    }

    public UUID currentUserId(String originalJwt) {
        try {
            CurrentUserResponse response = client.get()
                    .uri("/api/users/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + originalJwt)
                    .retrieve()
                    .body(CurrentUserResponse.class);
            if (response == null || response.id() == null) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de identidad");
            }

            return response.id();
        } catch (RestClientResponseException ex) {
            throw mapStatus(ex, "Identidad");
        } catch (ResourceAccessException ex) {
            throw mapAccess(ex, "Identidad");
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de identidad");
        }

    }

    public void promoteRole(String auth0Subject, String role) {
        try {
            client.put()
                    .uri("/api/users/{userId}/rol", auth0Subject)
                    .header(INTERNAL_KEY_HEADER, internalKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("rol", role))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw mapStatus(ex, "promoción de rol");
        } catch (ResourceAccessException ex) {
            throw mapAccess(ex, "promoción de rol");
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de identidad");
        }
    }

    public void addOrganizationMember(String organizationId, String auth0Subject) {
        try {
            client.post()
                    .uri("/api/auth0/organizations/{organizationId}/members", organizationId)
                    .header(INTERNAL_KEY_HEADER, internalKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("userId", auth0Subject))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw mapStatus(ex, "organización");
        } catch (ResourceAccessException ex) {
            throw mapAccess(ex, "organización");
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de identidad");
        }
    }

    public UserDetails getUser(UUID publicId) {
        try {
            UserDetails response = client.get()
                    .uri("/api/users/internal/{publicId}", publicId)
                    .header(INTERNAL_KEY_HEADER, internalKey)
                    .retrieve()
                    .body(UserDetails.class);
            if (response == null) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de identidad");
            }
            return response;
        } catch (RestClientResponseException ex) {
            throw mapStatus(ex, "usuario");
        } catch (ResourceAccessException ex) {
            throw mapAccess(ex, "Identidad");
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de identidad");
        }
    }

    /**
     * Crea la Auth0 Organization del conjunto vía identity-service. El miembro
     * ADMIN y su rol los determina identity desde el JWT del usuario: este método
     * jamás envía un userId ni un rol.
     */
    public String createAuth0Organization(UUID complexId, String displayName, String originalJwt) {
        try {
            CreateOrganizationResponse response = client.post()
                    .uri("/api/auth0/organizations")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + originalJwt)
                    .header(INTERNAL_KEY_HEADER, internalKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("name", "c_" + complexId, "displayName", displayName))
                    .retrieve()
                    .body(CreateOrganizationResponse.class);
            if (response == null || response.auth0OrganizationId() == null) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida al crear la organización");
            }
            return response.auth0OrganizationId();
        } catch (RestClientResponseException ex) {
            throw mapStatus(ex, "organización");
        } catch (ResourceAccessException ex) {
            throw mapAccess(ex, "organización");
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida al crear la organización");
        }
    }

    /**
     * Compensación: elimina la Auth0 Organization si falló la persistencia local.
     * Un 404 (org ya eliminada) se trata como éxito: la compensación es idempotente.
     */
    public void deleteAuth0Organization(String auth0OrganizationId, String originalJwt) {
        try {
            client.delete()
                    .uri("/api/auth0/organizations/{organizationId}", auth0OrganizationId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + originalJwt)
                    .header(INTERNAL_KEY_HEADER, internalKey)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                return;
            }
            throw mapStatus(ex, "organización");
        } catch (ResourceAccessException ex) {
            throw mapAccess(ex, "organización");
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida al eliminar la organización");
        }
    }

    private static ApiException mapStatus(RestClientResponseException ex, String resource) {
        int status = ex.getStatusCode().value();
        if (status == 401) {
            return new ApiException(HttpStatus.UNAUTHORIZED, "Identidad no autorizada");
        }
        if (status == 403) {
            return new ApiException(HttpStatus.FORBIDDEN, "Identidad sin acceso");
        }
        return new ApiException(HttpStatus.BAD_GATEWAY, "Servicio de identidad no respondió correctamente");
    }

    private static ApiException mapAccess(ResourceAccessException ex, String resource) {
        if (hasCause(ex, HttpTimeoutException.class) || hasCause(ex, SocketTimeoutException.class)) {
            return new ApiException(HttpStatus.GATEWAY_TIMEOUT, "Tiempo de espera agotado para identidad");
        }
        if (hasCause(ex, ConnectException.class)) {
            return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de identidad no disponible");
        }
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de identidad no disponible");
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }

    private record CurrentUserResponse(UUID id) {
    }

    public record UserDetails(String userId, String email, String nombres, String apellidos,
            String telefono, boolean activo, java.time.Instant createdAt, java.time.Instant updatedAt) {
    }

    private record CreateOrganizationResponse(String auth0OrganizationId) {
    }
}
