package co.edu.unicauca.notification_service.client;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.UUID;

import co.edu.unicauca.notification_service.exception.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Resuelve el {@code public_id} UUID del usuario reenviando su JWT a
 * {@code GET /api/users/me} (mismo patrón que {@code IdentityClient} de
 * community-service).
 */
@Component
public class IdentityClient {

	private final RestClient client;

	@Autowired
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
			throw mapStatus(ex);
		} catch (ResourceAccessException ex) {
			throw mapAccess(ex);
		} catch (RestClientException ex) {
			throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de identidad");
		}
	}

	private static ApiException mapStatus(RestClientResponseException ex) {
		int status = ex.getStatusCode().value();
		if (status == 401) {
			return new ApiException(HttpStatus.UNAUTHORIZED, "Identidad no autorizada");
		}
		if (status == 403) {
			return new ApiException(HttpStatus.FORBIDDEN, "Identidad sin acceso");
		}
		return new ApiException(HttpStatus.BAD_GATEWAY, "Servicio de identidad no respondió correctamente");
	}

	private static ApiException mapAccess(ResourceAccessException ex) {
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
}
