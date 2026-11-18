package co.edu.unicauca.notification_service.client;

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
				throw RestClientErrorMapper.invalidResponse("identidad");
			}
			return response.id();
		} catch (RestClientResponseException ex) {
			throw RestClientErrorMapper.status(ex, "identidad", "Identidad");
		} catch (ResourceAccessException ex) {
			throw RestClientErrorMapper.access(ex, "identidad");
		} catch (RestClientException ex) {
			throw RestClientErrorMapper.invalidResponse("identidad");
		}
	}

	private record CurrentUserResponse(UUID id) {
	}
}
