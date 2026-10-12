package co.edu.unicauca.notification_service.client;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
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
 * Lee el contexto del usuario en community-service desde
 * {@code GET /api/community/me} reenviando su JWT: membresías vigentes
 * (conjunto + rol) y solicitudes de vinculación pendientes. Es la fuente de
 * verdad de (conjunto, rol): el JWT no trae conjunto utilizable y este servicio
 * no mantiene censo propio.
 *
 * <p>Una sola llamada devuelve ambas listas, de modo que decidir si un usuario
 * puede registrar su token no cuesta dos viajes de red.
 */
@Component
public class CommunityClient {

	private final RestClient client;

	@Autowired
	public CommunityClient(@Qualifier("communityRestClient") RestClient client) {
		this.client = client;
	}

	public CommunityContext context(String originalJwt) {
		try {
			CommunityMeResponse response = client.get()
					.uri("/api/community/me")
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + originalJwt)
					.retrieve()
					.body(CommunityMeResponse.class);
			if (response == null || response.memberships() == null) {
				throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de comunidad");
			}
			return new CommunityContext(response.memberships(),
					response.pendingRequests() == null ? List.of() : response.pendingRequests());
		} catch (RestClientResponseException ex) {
			throw mapStatus(ex);
		} catch (ResourceAccessException ex) {
			throw mapAccess(ex);
		} catch (RestClientException ex) {
			throw new ApiException(HttpStatus.BAD_GATEWAY, "Respuesta inválida del servicio de comunidad");
		}
	}

	private static ApiException mapStatus(RestClientResponseException ex) {
		int status = ex.getStatusCode().value();
		if (status == 401) {
			return new ApiException(HttpStatus.UNAUTHORIZED, "Comunidad no autorizada");
		}
		if (status == 403) {
			return new ApiException(HttpStatus.FORBIDDEN, "Comunidad sin acceso");
		}
		return new ApiException(HttpStatus.BAD_GATEWAY, "Servicio de comunidad no respondió correctamente");
	}

	private static ApiException mapAccess(ResourceAccessException ex) {
		if (hasCause(ex, HttpTimeoutException.class) || hasCause(ex, SocketTimeoutException.class)) {
			return new ApiException(HttpStatus.GATEWAY_TIMEOUT, "Tiempo de espera agotado para comunidad");
		}
		if (hasCause(ex, ConnectException.class)) {
			return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de comunidad no disponible");
		}
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de comunidad no disponible");
	}

	private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
		for (Throwable cause = error; cause != null; cause = cause.getCause()) {
			if (type.isInstance(cause)) {
				return true;
			}
		}
		return false;
	}

	/** Membresía vigente: el {@code id} es el UUID público del conjunto. */
	public record MembershipView(UUID id, String role) {
	}

	/** Solicitud de vinculación pendiente del usuario. */
	public record PendingRequestView(UUID complexId, String status) {
	}

	/** Membresías vigentes y solicitudes pendientes del portador del JWT. */
	public record CommunityContext(List<MembershipView> memberships, List<PendingRequestView> pendingRequests) {

		/** ¿Tiene el usuario una solicitud de vinculación sin resolver en ese conjunto? */
		public boolean hasPendingRequestFor(UUID conjuntoId) {
			return pendingRequests.stream().anyMatch(pending -> conjuntoId.equals(pending.complexId()));
		}
	}

	private record CommunityMeResponse(List<MembershipView> memberships, List<PendingRequestView> pendingRequests) {
	}
}
