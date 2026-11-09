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
        server.createContext("/api/users/", exchange -> {
            AUTHORIZATION.set(exchange.getRequestHeaders().getFirst("Authorization"));
            INTERNAL_KEY.set(exchange.getRequestHeaders().getFirst("X-Internal-Key"));
            REQUEST_METHOD.set(exchange.getRequestMethod());
            REQUEST_BODY.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (DELAY_MS.get() > 0) {
                try {
                    Thread.sleep(DELAY_MS.get());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            respond(exchange);
        });
        server.start();
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange) {
        byte[] bytes = BODY.get() == null ? new byte[0] : BODY.get().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        try {
            int length = STATUS.get() == 204 ? -1 : bytes.length;
            exchange.sendResponseHeaders(STATUS.get(), length);
            if (length > 0) {
                exchange.getResponseBody().write(bytes);
            }
        } catch (IOException ignored) {
        } finally {
            exchange.close();
        }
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

    // ---- promoteRole ----

    @Test
    void promoteRoleShouldSendPutWithRoleBodyAndInternalKey() {
        reply(204, "");

        client(Duration.ofSeconds(3), "secret").promoteRole("auth0|g1", "RESIDENT");

        assertThat(REQUEST_METHOD.get()).isEqualTo("PUT");
        assertThat(REQUEST_BODY.get()).contains("\"rol\":\"RESIDENT\"");
        assertThat(INTERNAL_KEY.get()).isEqualTo("secret");
    }

    @Test
    void promoteRoleShouldMapRemoteStatuses() {
        reply(401, "{}");
        assertPromoteStatus(401);
        reply(403, "{}");
        assertPromoteStatus(403);
        reply(500, "{}");
        assertPromoteStatus(502);
    }

    @Test
    void promoteRoleShouldMapReadTimeoutTo504() {
        reply(204, "");
        DELAY_MS.set(350);
        try {
            assertThatThrownBy(() -> client(Duration.ofMillis(100), "secret").promoteRole("auth0|g1", "RESIDENT"))
                    .isInstanceOfSatisfying(ApiException.class,
                            error -> assertThat(error.getStatus().value()).isEqualTo(504));
        } finally {
            DELAY_MS.set(0);
        }
    }

    // ---- getUser ----

    @Test
    void findUserDistinguishesMissingIdentityFromTechnicalFailure() {
        reply(404, "{}");
        assertThat(client(Duration.ofSeconds(3), "secret").findUser(UUID.randomUUID())).isEmpty();
        assertThat(INTERNAL_KEY.get()).isEqualTo("secret");

        reply(503, "{}");
        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret").findUser(UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(502));
    }

    @Test
    void getUserShouldParseUserDetailsAndSendInternalKey() {
        reply(200, "{\"userId\":\"auth0|g1\",\"email\":\"g@example.com\",\"nombres\":\"Carlos\","
                + "\"apellidos\":\"Pérez\",\"telefono\":\"300\",\"activo\":true}");

        IdentityClient.UserDetails user = client(Duration.ofSeconds(3), "secret")
                .getUser(UUID.randomUUID());

        assertThat(user.userId()).isEqualTo("auth0|g1");
        assertThat(user.email()).isEqualTo("g@example.com");
        assertThat(user.nombres()).isEqualTo("Carlos");
        assertThat(user.apellidos()).isEqualTo("Pérez");
        assertThat(user.activo()).isTrue();
        assertThat(INTERNAL_KEY.get()).isEqualTo("secret");
    }

    @Test
    void getUserShouldReturn502WhenIdentityAnswersWithoutBody() {
        reply(200, "");

        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret").getUser(UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(502));
    }

    @Test
    void getUserShouldMapRemoteStatuses() {
        reply(401, "{}");
        assertGetUserStatus(401);
        reply(403, "{}");
        assertGetUserStatus(403);
        reply(500, "{}");
        assertGetUserStatus(502);
    }

    @Test
    void getUserShouldMapReadTimeoutTo504() {
        reply(200, "{}");
        DELAY_MS.set(350);
        try {
            assertThatThrownBy(() -> client(Duration.ofMillis(100), "secret").getUser(UUID.randomUUID()))
                    .isInstanceOfSatisfying(ApiException.class,
                            error -> assertThat(error.getStatus().value()).isEqualTo(504));
        } finally {
            DELAY_MS.set(0);
        }
    }

    // ---- deactivateUser ----

    @Test
    void deactivateUserShouldSendDeleteWithInternalKeyAndPublicId() {
        reply(204, "");
        UUID publicId = UUID.randomUUID();

        client(Duration.ofSeconds(3), "secret").deactivateUser(publicId);

        assertThat(REQUEST_METHOD.get()).isEqualTo("DELETE");
        assertThat(INTERNAL_KEY.get()).isEqualTo("secret");
        assertThat(AUTHORIZATION.get()).isNull();
    }

    @Test
    void deactivateUserShouldTreat404AsSuccess() {
        reply(404, "{}");

        client(Duration.ofSeconds(3), "secret").deactivateUser(UUID.randomUUID());

        assertThat(REQUEST_METHOD.get()).isEqualTo("DELETE");
    }

    @Test
    void deactivateUserShouldMapRemoteStatuses() {
        reply(401, "{}");
        assertDeactivateStatus(401);
        reply(403, "{}");
        assertDeactivateStatus(403);
        reply(500, "{}");
        assertDeactivateStatus(502);
    }

    // ---- addOrganizationMember ----

    @Test
    void addOrganizationMemberShouldOmitRolWhenNotProvided() {
        reply(204, "");

        client(Duration.ofSeconds(3), "secret").addOrganizationMember("org_1", "auth0|g1");

        assertThat(REQUEST_METHOD.get()).isEqualTo("POST");
        assertThat(REQUEST_BODY.get()).contains("\"userId\":\"auth0|g1\"").doesNotContain("\"rol\"");
    }

    @Test
    void addOrganizationMemberShouldOmitBlankRol() {
        reply(204, "");

        client(Duration.ofSeconds(3), "secret").addOrganizationMember("org_1", "auth0|g1", "   ");

        assertThat(REQUEST_BODY.get()).doesNotContain("\"rol\"");
    }

    @Test
    void addOrganizationMemberShouldMapRemoteStatuses() {
        reply(401, "{}");
        assertAddMemberStatus(401);
        reply(403, "{}");
        assertAddMemberStatus(403);
        reply(500, "{}");
        assertAddMemberStatus(502);
    }

    // ---- createStaffUser ----

    @Test
    void createStaffUserShouldReturn502WhenIdentityOmitsPublicId() {
        reply(200, "{\"userId\":\"auth0|g1\"}");

        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret")
                .createStaffUser("g@example.com", "Carlos", "Pérez", "300"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(502));
    }

    @Test
    void createStaffUserShouldReturn502WhenIdentityOmitsUserId() {
        reply(200, "{\"publicId\":\"" + UUID.randomUUID() + "\"}");

        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret")
                .createStaffUser("g@example.com", "Carlos", "Pérez", "300"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(502));
    }

    @Test
    void createStaffUserShouldMapRemoteStatuses() {
        reply(401, "{}");
        assertCreateStaffStatus(401);
        reply(403, "{}");
        assertCreateStaffStatus(403);
        reply(500, "{}");
        assertCreateStaffStatus(502);
    }

    // ---- connection failures ----

    @Test
    void connectionRefusedShouldMapTo503() {
        assertThatThrownBy(() -> unreachableClient().currentUserId("token"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(503));
    }

    @Test
    void connectionRefusedShouldMapTo503WhenPromotingRole() {
        assertThatThrownBy(() -> unreachableClient().promoteRole("auth0|g1", "RESIDENT"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(503));
    }

    @Test
    void connectionRefusedShouldMapTo503WhenGettingUser() {
        assertThatThrownBy(() -> unreachableClient().getUser(UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(503));
    }

    @Test
    void connectionRefusedShouldMapTo503WhenDeactivatingUser() {
        assertThatThrownBy(() -> unreachableClient().deactivateUser(UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(503));
    }

    @Test
    void connectionRefusedShouldMapTo503WhenAddingOrganizationMember() {
        assertThatThrownBy(() -> unreachableClient().addOrganizationMember("org_1", "auth0|g1"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(503));
    }

    @Test
    void connectionRefusedShouldMapTo503WhenCreatingOrganization() {
        assertThatThrownBy(() -> unreachableClient().createAuth0Organization(UUID.randomUUID(), "Conjunto", "token"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(503));
    }

    @Test
    void connectionRefusedShouldMapTo503WhenDeletingOrganization() {
        assertThatThrownBy(() -> unreachableClient().deleteAuth0Organization("org_1", "token"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(503));
    }

    @Test
    void connectionRefusedShouldMapTo503WhenCreatingStaffUser() {
        assertThatThrownBy(() -> unreachableClient().createStaffUser("g@example.com", "C", "P", "300"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(503));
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

    private static void assertPromoteStatus(int expected) {
        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret").promoteRole("auth0|g1", "RESIDENT"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(expected));
    }

    private static void assertGetUserStatus(int expected) {
        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret").getUser(UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(expected));
    }

    private static void assertDeactivateStatus(int expected) {
        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret").deactivateUser(UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(expected));
    }

    private static void assertAddMemberStatus(int expected) {
        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret").addOrganizationMember("org_1", "auth0|g1"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(expected));
    }

    private static void assertCreateStaffStatus(int expected) {
        assertThatThrownBy(() -> client(Duration.ofSeconds(3), "secret")
                .createStaffUser("g@example.com", "Carlos", "Pérez", "300"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatus().value()).isEqualTo(expected));
    }

    /**
     * Cliente apuntando a un puerto cerrado: fuerza {@code ConnectException} para
     * ejercitar la traducción a 503 de {@code IdentityClient.mapAccess}.
     */
    private static IdentityClient unreachableClient() {
        int closedPort;
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo reservar un puerto libre", ex);
        }
        RestClient rest = RestClient.builder()
                .requestFactory(new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build()))
                .baseUrl("http://127.0.0.1:" + closedPort)
                .build();
        return new IdentityClient(rest, "secret");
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
