package co.edu.unicauca.notification_service.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;

import co.edu.unicauca.notification_service.exception.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CommunityClientTest {

	private final ClientHttpFixture http = new ClientHttpFixture();

	@AfterEach
	void stop() {
		http.close();
	}

	@Test
	void readsMembershipsAndPendingRequestsIgnoringUnknownFields() throws Exception {
		UUID conjunto = UUID.randomUUID();
		UUID pendingConjunto = UUID.randomUUID();
		http.start(200,
				"""
				{"memberships":[{"id":"%s","name":"X","role":"ADMIN","extra":1}],
				"pendingRequests":[{"id":"%s","complexId":"%s","complexName":"Y","status":"PENDING"}],
				"tokenRefreshRequired":false}""".formatted(conjunto, UUID.randomUUID(), pendingConjunto));

		var context = new CommunityClient(http.client()).context("jwt-usuario");

		assertThat(context.memberships()).hasSize(1);
		assertThat(context.memberships().get(0).id()).isEqualTo(conjunto);
		assertThat(context.memberships().get(0).role()).isEqualTo("ADMIN");
		assertThat(context.hasPendingRequestFor(pendingConjunto)).isTrue();
		assertThat(context.hasPendingRequestFor(conjunto)).isFalse();
	}

	@Test
	void toleratesAResponseWithoutPendingRequests() throws Exception {
		http.start(200, "{\"memberships\":[]}");

		var context = new CommunityClient(http.client()).context("jwt");

		assertThat(context.memberships()).isEmpty();
		assertThat(context.pendingRequests()).isEmpty();
		assertThat(context.hasPendingRequestFor(UUID.randomUUID())).isFalse();
	}

	@Test
	void mapsErrorStatuses() throws Exception {
		assertStatus(401, HttpStatus.UNAUTHORIZED);
		assertStatus(403, HttpStatus.FORBIDDEN);
		assertStatus(500, HttpStatus.BAD_GATEWAY);
	}

	@Test
	void mapsTimeoutAndConnectionFailure() throws Exception {
		http.startDelayed(200, "{\"memberships\":[]}", 1500);
		CommunityClient slow = new CommunityClient(http.restClient("http://127.0.0.1:" + http.port(),
				Duration.ofMillis(50), Duration.ofMillis(50)));

		assertThatThrownBy(() -> slow.context("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.GATEWAY_TIMEOUT);

		CommunityClient down = new CommunityClient(http.restClient("http://127.0.0.1:1", Duration.ofSeconds(1),
				Duration.ofSeconds(1)));
		assertThatThrownBy(() -> down.context("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
	}

	private void assertStatus(int upstream, HttpStatus expected) throws Exception {
		http.start(upstream, "{\"message\":\"x\"}");
		CommunityClient client = new CommunityClient(http.client());
		assertThatThrownBy(() -> client.context("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(expected);
		stop();
	}
}
