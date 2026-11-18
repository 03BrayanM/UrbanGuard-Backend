package co.edu.unicauca.notification_service.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;

import co.edu.unicauca.notification_service.exception.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Cliente probado contra HTTP real (sin mocks del framework): verifica URLs,
 * headers, mapeo de estados y timeouts.
 */
class IdentityClientTest {

	private final ClientHttpFixture http = new ClientHttpFixture();

	@AfterEach
	void stop() {
		http.close();
	}

	@Test
	void resolvesPublicIdForwardingUserJwt() throws Exception {
		UUID id = UUID.randomUUID();
		http.start(200, "{\"id\":\"" + id + "\"}");
		IdentityClient client = new IdentityClient(http.client());

		UUID resolved = client.currentUserId("jwt-usuario");

		assertThat(resolved).isEqualTo(id);
		assertThat(http.authorization().get()).isEqualTo("Bearer jwt-usuario");
		assertThat(http.requestPath().get()).isEqualTo("/api/users/me");
	}

	@Test
	void mapsErrorStatuses() throws Exception {
		assertStatus(401, HttpStatus.UNAUTHORIZED);
		assertStatus(403, HttpStatus.FORBIDDEN);
		assertStatus(500, HttpStatus.BAD_GATEWAY);
	}

	@Test
	void mapsTimeoutAndConnectionFailure() throws Exception {
		http.startDelayed(200, "{\"id\":\"" + UUID.randomUUID() + "\"}", 1500);
		IdentityClient slow = new IdentityClient(http.restClient("http://127.0.0.1:" + http.port(),
				Duration.ofMillis(50), Duration.ofMillis(50)));

		assertThatThrownBy(() -> slow.currentUserId("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.GATEWAY_TIMEOUT);

		IdentityClient down = new IdentityClient(http.restClient("http://127.0.0.1:1", Duration.ofSeconds(1),
				Duration.ofSeconds(1)));
		assertThatThrownBy(() -> down.currentUserId("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
	}

	@Test
	void emptyBodyIsBadGateway() throws Exception {
		http.start(204, "");
		IdentityClient client = new IdentityClient(http.client());

		assertThatThrownBy(() -> client.currentUserId("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.BAD_GATEWAY);
	}

	private void assertStatus(int upstream, HttpStatus expected) throws Exception {
		http.start(upstream, "{\"message\":\"x\"}");
		IdentityClient client = new IdentityClient(http.client());
		assertThatThrownBy(() -> client.currentUserId("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(expected);
		stop();
	}
}
