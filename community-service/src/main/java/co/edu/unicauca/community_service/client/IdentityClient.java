package co.edu.unicauca.community_service.client;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.UUID;

import co.edu.unicauca.community_service.exception.ApiException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class IdentityClient {

    private final RestClient client;

    public IdentityClient(@Qualifier("identityRestClient") RestClient client) {
        this.client = client;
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
            int status = ex.getStatusCode().value();
            if (status == 401) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "Identidad no autorizada");
            }
            if (status == 403) {
                throw new ApiException(HttpStatus.FORBIDDEN, "Identidad sin acceso");
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Servicio de identidad no respondió correctamente");
        } catch (ResourceAccessException ex) {
            if (hasCause(ex, HttpTimeoutException.class) || hasCause(ex, SocketTimeoutException.class)) {
                throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "Tiempo de espera agotado para identidad");
            }
            if (hasCause(ex, ConnectException.class)) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de identidad no disponible");
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de identidad no disponible");
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de identidad");
        }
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
}
