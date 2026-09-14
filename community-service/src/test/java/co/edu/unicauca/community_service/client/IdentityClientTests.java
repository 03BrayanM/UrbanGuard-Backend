package co.edu.unicauca.community_service.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import co.edu.unicauca.community_service.exception.ApiException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

class IdentityClientTests {

    private static HttpServer server;
    private static final AtomicInteger STATUS = new AtomicInteger(200);
    private static final AtomicReference<String> BODY = new AtomicReference<>();
    private static final AtomicReference<String> AUTHORIZATION = new AtomicReference<>();
    private static final AtomicInteger DELAY_MS = new AtomicInteger();

    @BeforeAll
    static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/users/me", exchange -> {
            AUTHORIZATION.set(exchange.getRequestHeaders().getFirst("Authorization"));
            if (DELAY_MS.get() > 0) {
                try {
                    Thread.sleep(DELAY_MS.get());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] bytes = BODY.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(STATUS.get(), bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (IOException ignored) {
                // El cliente puede cerrar la conexión al agotar el timeout.
            } finally {
                exchange.close();
            }
        });
        server.start();
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Test
    void forwardsOriginalBearerAndUsesReturnedUuid() {
        UUID expected = UUID.randomUUID();
        reply(200, "{\"id\":\"" + expected + "\"}");
        assertThat(client(Duration.ofSeconds(3)).currentUserId("exact.jwt.value")).isEqualTo(expected);
        assertThat(AUTHORIZATION.get()).isEqualTo("Bearer exact.jwt.value");
    }

    @Test
    void mapsRemote401And403() {
        reply(401, "{}");
        assertStatus(401);
        reply(403, "{}");
        assertStatus(403);
    }

    @Test
    void mapsRemote5xxAndInvalidResponsesTo502() {
        reply(500, "{}");
        assertStatus(502);
        reply(200, "{}");
        assertStatus(502);
        reply(200, "{\"id\":\"not-a-uuid\"}");
        assertStatus(502);
    }

    @Test
    void mapsReadTimeoutTo504() {
        reply(200, "{\"id\":\"" + UUID.randomUUID() + "\"}");
        DELAY_MS.set(350);
        try {
            assertThatThrownBy(() -> client(Duration.ofMillis(100)).currentUserId("token"))
                    .isInstanceOfSatisfying(ApiException.class,
                            error -> assertThat(error.getStatus().value()).isEqualTo(504));
        } finally {
            DELAY_MS.set(0);
        }
    }

    private static void reply(int status, String body) {
        STATUS.set(status);
        BODY.set(body);
        DELAY_MS.set(0);
    }

    private static void assertStatus(int expected) {
        assertThatThrownBy(() -> client(Duration.ofSeconds(3)).currentUserId("token"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(expected));
    }

    private static IdentityClient client(Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        RestClient rest = RestClient.builder()
                .requestFactory(factory)
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .build();
        return new IdentityClient(rest);
    }
}
