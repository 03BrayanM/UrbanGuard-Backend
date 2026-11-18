package co.edu.unicauca.notification_service.client;

import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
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
				throw RestClientErrorMapper.invalidResponse("comunidad");
			}
			return new CommunityContext(response.memberships(),
					response.pendingRequests() == null ? List.of() : response.pendingRequests());
		} catch (RestClientResponseException ex) {
			throw RestClientErrorMapper.status(ex, "comunidad", "Comunidad");
		} catch (ResourceAccessException ex) {
			throw RestClientErrorMapper.access(ex, "comunidad");
		} catch (RestClientException ex) {
			throw RestClientErrorMapper.invalidResponse("comunidad");
		}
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
