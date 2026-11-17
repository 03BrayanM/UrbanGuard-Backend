package co.edu.unicauca.security_service.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IdentityGuardClientTest {
    private static HttpServer server;
    private static final AtomicInteger status = new AtomicInteger(200);
    private static final AtomicReference<String> response = new AtomicReference<>("{}");
    private static final AtomicReference<String> received = new AtomicReference<>();

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/users/internal", exchange -> {
            received.set(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("X-Internal-Key"));
            byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @BeforeEach
    void reset() {
        status.set(200);
        response.set("{}");
        received.set(null);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private IdentityGuardClient client() {
        return new IdentityGuardClient(baseUrl(), "test-key");
    }

    @Test
    void resolvesGuardNameFromInternalEndpoint() {
        UUID guardId = UUID.randomUUID();
        response.set("""
                {"publicId":"%s","userId":"auth0|abc","email":"jesus@gmail.com",
                 "nombres":"Jesus","apellidos":"Zuñiga","telefono":"3204784630","activo":true}
                """.formatted(guardId));

        IdentityGuardClient.GuardProfile profile = client().findById(guardId);

        assertThat(profile).isNotNull();
        assertThat(profile.firstName()).isEqualTo("Jesus");
        assertThat(profile.lastName()).isEqualTo("Zuñiga");
        assertThat(profile.fullName()).isEqualTo("Jesus Zuñiga");
        assertThat(profile.documentNumber()).isNull();
        assertThat(profile.email()).isEqualTo("jesus@gmail.com");
        assertThat(received.get())
                .isEqualTo("GET /api/users/internal/" + guardId + " test-key");
    }

    @Test
    void composesNameWhenOnlyOnePartExists() {
        response.set("{\"nombres\":\"Jesus\",\"email\":\"jesus@gmail.com\"}");

        IdentityGuardClient.GuardProfile profile = client().findById(UUID.randomUUID());

        assertThat(profile).isNotNull();
        assertThat(profile.fullName()).isEqualTo("Jesus");
        assertThat(profile.lastName()).isNull();
    }

    @Test
    void returnsNullWhenNameIsMissing() {
        response.set("{\"publicId\":\"x\",\"email\":\"jesus@gmail.com\"}");

        assertThat(client().findById(UUID.randomUUID())).isNull();
    }

    @Test
    void returnsNullWhenIdentityRejectsTheCall() {
        status.set(403);
        response.set("{\"message\":\"Acceso denegado\"}");

        assertThat(client().findById(UUID.randomUUID())).isNull();
    }

    @Test
    void doesNotCallIdentityWithoutInternalKey() {
        IdentityGuardClient withoutKey = new IdentityGuardClient(baseUrl(), " ");

        assertThat(withoutKey.findById(UUID.randomUUID())).isNull();
        assertThat(received.get()).isNull();
    }

    @Test
    void doesNotCallIdentityWithNullInternalKey() {
        IdentityGuardClient withoutKey = new IdentityGuardClient(baseUrl(), null);

        assertThat(withoutKey.findById(UUID.randomUUID())).isNull();
        assertThat(received.get()).isNull();
    }
}
