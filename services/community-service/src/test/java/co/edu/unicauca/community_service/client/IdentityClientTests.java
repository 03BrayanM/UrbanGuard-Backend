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
    private static final AtomicReference<String> INTERNAL_KEY = new AtomicReference<>();
    private static final AtomicReference<String> REQUEST_METHOD = new AtomicReference<>();
    private static final AtomicReference<String> REQUEST_BODY = new AtomicReference<>();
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
        server.createContext("/api/auth0/organizations", exchange -> {
            AUTHORIZATION.set(exchange.getRequestHeaders().getFirst("Authorization"));
            INTERNAL_KEY.set(exchange.getRequestHeaders().getFirst("X-Internal-Key"));
            REQUEST_METHOD.set(exchange.getRequestMethod());
            REQUEST_BODY.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = BODY.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            try {
                int length = STATUS.get() == 204 ? -1 : bytes.length;
                exchange.sendResponseHeaders(STATUS.get(), length);
                if (length > 0) {
                    exchange.getResponseBody().write(bytes);
                }
            } catch (IOException ignored) {
                // El cliente puede cerrar la conexión al agotar el timeout.
            } finally {
                exchange.close();
            }
        });
        server.createContext("/api/users/staff", exchange -> {
            AUTHORIZATION.set(exchange.getRequestHeaders().getFirst("Authorization"));
            INTERNAL_KEY.set(exchange.getRequestHeaders().getFirst("X-Internal-Key"));
            REQUEST_METHOD.set(exchange.getRequestMethod());
            REQUEST_BODY.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = BODY.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(STATUS.get(), bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (IOException ignored) {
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

    @Test
    void createsOrganizationForwardingJwtInternalKeyAndDisplayName() {
        UUID complexId = UUID.randomUUID();
        reply(200, "{\"auth0OrganizationId\":\"org_1\"}");

        String orgId = client(Duration.ofSeconds(3), "secret").createAuth0Organization(
                complexId, "Mi Conjunto", "jwt.value");

        assertThat(orgId).isEqualTo("org_1");
        assertThat(REQUEST_METHOD.get()).isEqualTo("POST");
        assertThat(AUTHORIZATION.get()).isEqualTo("Bearer jwt.value");
        assertThat(INTERNAL_KEY.get()).isEqualTo("secret");
        assertThat(REQUEST_BODY.get()).contains("\"c_" + complexId + "\"").contains("\"Mi Conjunto\"");
    }

    @Test
    void createOrganizationInvalidResponseIs502() {
        reply(200, "{}");
        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret")
                .createAuth0Organization(UUID.randomUUID(), "Mi Conjunto", "token"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(502));
    }

    @Test
    void deleteOrganization404IsTreatedAsSuccess() {
        reply(404, "{}");
        client(Duration.ofSeconds(3), "secret").deleteAuth0Organization("org_1", "token");
        assertThat(REQUEST_METHOD.get()).isEqualTo("DELETE");
        assertThat(INTERNAL_KEY.get()).isEqualTo("secret");
    }

    @Test
    void deleteOrganizationMapsRemoteFailures() {
        reply(500, "{}");
        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret")
                .deleteAuth0Organization("org_1", "token"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(502));
    }

    @Test
    void createStaffUserForwardsInternalKeyAndParsesPublicId() {
        UUID publicId = UUID.randomUUID();
        reply(201, "{\"publicId\":\"" + publicId
                + "\",\"userId\":\"auth0|g1\",\"email\":\"g@example.com\",\"nombres\":\"Carlos\","
                + "\"apellidos\":\"Pérez\",\"telefono\":\"300\",\"activo\":true,\"created\":true}");

        IdentityClient.StaffUser staff = client(Duration.ofSeconds(3), "secret")
                .createStaffUser("g@example.com", "Carlos", "Pérez", "300");

        assertThat(staff.publicId()).isEqualTo(publicId);
        assertThat(staff.userId()).isEqualTo("auth0|g1");
        assertThat(staff.created()).isTrue();
        assertThat(INTERNAL_KEY.get()).isEqualTo("secret");
        assertThat(REQUEST_METHOD.get()).isEqualTo("POST");
        assertThat(REQUEST_BODY.get()).contains("\"email\":\"g@example.com\"");
    }

    @Test
    void addOrganizationMemberIncludesRolWhenProvided() {
        reply(204, "");
        // HttpServer with empty body and 204 — need a context that accepts members path
        client(Duration.ofSeconds(3), "secret").addOrganizationMember("org_1", "auth0|g1", "GUARD");
        assertThat(REQUEST_BODY.get()).contains("\"userId\":\"auth0|g1\"").contains("\"rol\":\"GUARD\"");
        assertThat(INTERNAL_KEY.get()).isEqualTo("secret");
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
        return client(readTimeout, "");
    }

    private static IdentityClient client(Duration readTimeout, String internalKey) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        RestClient rest = RestClient.builder()
                .requestFactory(factory)
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .build();
        return new IdentityClient(rest, internalKey);
    }
}
