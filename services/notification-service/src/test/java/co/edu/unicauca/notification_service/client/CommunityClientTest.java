package co.edu.unicauca.notification_service.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import co.edu.unicauca.notification_service.exception.ApiException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

class CommunityClientTest {

	private HttpServer server;

	@AfterEach
	void stop() {
		if (server != null) {
			server.stop(0);
		}
	}

	@Test
	void readsMembershipsAndPendingRequestsIgnoringUnknownFields() throws Exception {
		UUID conjunto = UUID.randomUUID();
		UUID pendingConjunto = UUID.randomUUID();
		start(200, """
				{"memberships":[{"id":"%s","name":"X","role":"ADMIN","extra":1}],
				"pendingRequests":[{"id":"%s","complexId":"%s","complexName":"Y","status":"PENDING"}],
				"tokenRefreshRequired":false}""".formatted(conjunto, UUID.randomUUID(), pendingConjunto));

		var context = new CommunityClient(client()).context("jwt-usuario");

		assertThat(context.memberships()).hasSize(1);
		assertThat(context.memberships().get(0).id()).isEqualTo(conjunto);
		assertThat(context.memberships().get(0).role()).isEqualTo("ADMIN");
		assertThat(context.hasPendingRequestFor(pendingConjunto)).isTrue();
		assertThat(context.hasPendingRequestFor(conjunto)).isFalse();
	}

	@Test
	void toleratesAResponseWithoutPendingRequests() throws Exception {
		start(200, "{\"memberships\":[]}");

		var context = new CommunityClient(client()).context("jwt");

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
		startDelayed(200, "{\"memberships\":[]}", 1500);
		CommunityClient slow = new CommunityClient(restClient("http://127.0.0.1:" + port(),
				Duration.ofMillis(50), Duration.ofMillis(50)));

		assertThatThrownBy(() -> slow.context("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.GATEWAY_TIMEOUT);

		CommunityClient down = new CommunityClient(restClient("http://127.0.0.1:1", Duration.ofSeconds(1),
				Duration.ofSeconds(1)));
		assertThatThrownBy(() -> down.context("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
	}

	private void assertStatus(int upstream, HttpStatus expected) throws Exception {
		start(upstream, "{\"message\":\"x\"}");
		CommunityClient client = new CommunityClient(client());
		assertThatThrownBy(() -> client.context("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(expected);
		stop();
	}

	private RestClient client() {
		return restClient("http://127.0.0.1:" + port(), Duration.ofSeconds(2), Duration.ofSeconds(3));
	}

	private RestClient restClient(String baseUrl, Duration connect, Duration read) {
		HttpClient http = HttpClient.newBuilder().connectTimeout(connect).build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
		factory.setReadTimeout(read);
		return RestClient.builder().requestFactory(factory).baseUrl(baseUrl).build();
	}

	private void start(int status, String body) throws IOException {
		startWithDelay(status, body, 0);
	}

	private void startDelayed(int status, String body, long millis) throws IOException {
		startWithDelay(status, body, millis);
	}

	private void startWithDelay(int status, String body, long millis) throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		server.createContext("/", exchange -> {
			if (millis > 0) {
				try {
					Thread.sleep(millis);
				} catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			}
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length);
			try (OutputStream output = exchange.getResponseBody()) {
				output.write(bytes);
			}
		});
		server.start();
	}

	private int port() {
		return server.getAddress().getPort();
	}
}
