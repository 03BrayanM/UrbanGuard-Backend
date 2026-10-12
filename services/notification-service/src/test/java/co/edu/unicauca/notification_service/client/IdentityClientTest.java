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

/**
 * Cliente probado contra HTTP real (sin mocks del framework): verifica URLs,
 * headers, mapeo de estados y timeouts.
 */
class IdentityClientTest {

	private HttpServer server;

	@AfterEach
	void stop() {
		if (server != null) {
			server.stop(0);
		}
	}

	@Test
	void resolvesPublicIdForwardingUserJwt() throws Exception {
		UUID id = UUID.randomUUID();
		start(200, "{\"id\":\"" + id + "\"}");
		IdentityClient client = client();

		UUID resolved = client.currentUserId("jwt-usuario");

		assertThat(resolved).isEqualTo(id);
		assertThat(receivedAuth.get()).isEqualTo("Bearer jwt-usuario");
		assertThat(receivedPath.get()).isEqualTo("/api/users/me");
	}

	@Test
	void mapsErrorStatuses() throws Exception {
		assertStatus(401, HttpStatus.UNAUTHORIZED);
		assertStatus(403, HttpStatus.FORBIDDEN);
		assertStatus(500, HttpStatus.BAD_GATEWAY);
	}

	@Test
	void mapsTimeoutAndConnectionFailure() throws Exception {
		startDelayed(200, "{\"id\":\"" + UUID.randomUUID() + "\"}", 1500);
		IdentityClient slow = new IdentityClient(restClient("http://127.0.0.1:" + port(),
				Duration.ofMillis(50), Duration.ofMillis(50)));

		assertThatThrownBy(() -> slow.currentUserId("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.GATEWAY_TIMEOUT);

		IdentityClient down = new IdentityClient(restClient("http://127.0.0.1:1", Duration.ofSeconds(1),
				Duration.ofSeconds(1)));
		assertThatThrownBy(() -> down.currentUserId("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
	}

	@Test
	void emptyBodyIsBadGateway() throws Exception {
		start(204, "");
		IdentityClient client = client();

		assertThatThrownBy(() -> client.currentUserId("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(HttpStatus.BAD_GATEWAY);
	}

	private void assertStatus(int upstream, HttpStatus expected) throws Exception {
		start(upstream, "{\"message\":\"x\"}");
		IdentityClient client = client();
		assertThatThrownBy(() -> client.currentUserId("jwt"))
				.isInstanceOf(ApiException.class)
				.extracting(ex -> ((ApiException) ex).getStatus())
				.isEqualTo(expected);
		stop();
	}

	private IdentityClient client() {
		return new IdentityClient(restClient("http://127.0.0.1:" + port(), Duration.ofSeconds(2),
				Duration.ofSeconds(3)));
	}

	private RestClient restClient(String baseUrl, Duration connect, Duration read) {
		HttpClient http = HttpClient.newBuilder().connectTimeout(connect).build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
		factory.setReadTimeout(read);
		return RestClient.builder().requestFactory(factory).baseUrl(baseUrl).build();
	}

	private final java.util.concurrent.atomic.AtomicReference<String> receivedAuth =
			new java.util.concurrent.atomic.AtomicReference<>();
	private final java.util.concurrent.atomic.AtomicReference<String> receivedPath =
			new java.util.concurrent.atomic.AtomicReference<>();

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
			receivedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			receivedPath.set(exchange.getRequestURI().getPath());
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
