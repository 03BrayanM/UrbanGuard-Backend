package co.edu.unicauca.security_service.client;

import co.edu.unicauca.security_service.exception.CheckpointApiException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CommunityAuthorizationClientTest {
    private static HttpServer server;
    private static final AtomicInteger status = new AtomicInteger(200);
    private static final AtomicReference<String> response = new AtomicReference<>();
    private static final AtomicReference<String> received = new AtomicReference<>();
    private static final UUID ACTOR = UUID.randomUUID();

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/complexes", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.set(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("Authorization") + " "
                    + exchange.getRequestHeaders().getFirst("X-Internal-Key") + " " + body);
            sendResponse(exchange);
        });
        server.createContext("/api/complexes", exchange -> {
            received.set(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("Authorization"));
            sendResponse(exchange);
        });
        server.start();
    }

    private static void sendResponse(com.sun.net.httpserver.HttpExchange exchange) throws java.io.IOException {
        byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status.get(), bytes.length);
        try (var out = exchange.getResponseBody()) { out.write(bytes); }
    }

    @AfterAll
    static void stop() { server.stop(0); }

    private CommunityAuthorizationClient client() {
        return new CommunityAuthorizationClient("http://127.0.0.1:" + server.getAddress().getPort(), "test-key");
    }

    @Test
    void sendsOriginalBearerAndInternalKeyAndRequiresAdmin() {
        status.set(200);
        response.set("{\"actorUserId\":\"" + ACTOR + "\",\"authorized\":true}");
        UUID complex = UUID.randomUUID();
        assertThat(client().requireAdmin(complex, "Bearer original-token")).isEqualTo(ACTOR);
        assertThat(received.get()).contains(complex.toString(), "Bearer original-token", "test-key", "ADMIN");
    }

    @Test
    void sendsOriginalBearerAndInternalKeyAndRequiresGuard() {
        status.set(200);
        response.set("{\"actorUserId\":\"" + ACTOR + "\",\"authorized\":true}");
        UUID complex = UUID.randomUUID();
        assertThat(client().requireGuard(complex, "Bearer original-token")).isEqualTo(ACTOR);
        assertThat(received.get()).contains(complex.toString(), "Bearer original-token", "test-key", "GUARD");
    }

    @Test
    void failsClosedForDenialMalformedAndUpstreamErrors() {
        UUID complex = UUID.randomUUID();
        status.set(200);
        response.set("{\"actorUserId\":\"" + ACTOR + "\",\"authorized\":false}");
        assertThatThrownBy(() -> client().requireAdmin(complex, "Bearer t"))
                .isInstanceOfSatisfying(CheckpointApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.FORBIDDEN));
        response.set("{}");
        assertThatThrownBy(() -> client().requireAdmin(complex, "Bearer t"))
                .isInstanceOfSatisfying(CheckpointApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
        response.set("{\"actorUserId\":\"" + ACTOR + "\"}");
        assertThatThrownBy(() -> client().requireGuard(complex, "Bearer t"))
                .isInstanceOfSatisfying(CheckpointApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
        response.set("not-json");
        assertThatThrownBy(() -> client().requireGuard(complex, "Bearer t"))
                .isInstanceOfSatisfying(CheckpointApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
        status.set(401);
        assertThatThrownBy(() -> client().requireAdmin(complex, "Bearer t"))
                .isInstanceOfSatisfying(CheckpointApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
        status.set(500);
        assertThatThrownBy(() -> client().requireAdmin(complex, "Bearer t"))
                .isInstanceOfSatisfying(CheckpointApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void refusesMissingInternalKey() {
        assertThatThrownBy(() -> new CommunityAuthorizationClient("http://localhost:1", "")
                .requireAdmin(UUID.randomUUID(), "Bearer t"))
                .isInstanceOfSatisfying(CheckpointApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void failsClosedWhenCommunityCannotBeReached() {
        assertThatThrownBy(() -> new CommunityAuthorizationClient("http://127.0.0.1:1", "test-key")
                .requireGuard(UUID.randomUUID(), "Bearer t"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void requiresAnActiveResidentInTheSelectedUnit() {
        UUID complex = UUID.randomUUID();
        UUID unit = UUID.randomUUID();
        UUID resident = UUID.randomUUID();
        status.set(200);
        response.set("[{\"id\":\"" + unit + "\",\"identifier\":\"101\",\"residents\":["
                + "{\"userId\":\"" + resident + "\",\"fullName\":\"Ana Pérez\",\"active\":true}]}]");

        client().requireActiveResident(complex, "Bearer token", unit, resident, "Ana Pérez");

        assertThat(received.get()).contains(
                "GET /api/complexes/" + complex + "/census?estado=activos", "Bearer token");
    }

    @Test
    void acceptsAnActiveOwnerTenantWithoutUserId() {
        UUID unit = UUID.randomUUID();
        UUID ownerTenant = UUID.randomUUID();
        status.set(200);
        response.set("[{\"id\":\"" + unit + "\",\"identifier\":\"101\",\"residents\":["
                + "{\"ownerTenantId\":\"" + ownerTenant + "\",\"fullName\":\"Ana Pérez\",\"active\":true}]}]");

        client().requireActiveResident(UUID.randomUUID(), "Bearer token", unit, null, "ana pérez");
    }

    @Test
    void rejectsMissingOrUnmatchedResidentSelection() {
        UUID unit = UUID.randomUUID();
        UUID resident = UUID.randomUUID();
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", null, resident, "Ana"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", unit, resident, null))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", unit, resident, " "))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));

        status.set(200);
        response.set("[{\"id\":\"" + unit + "\",\"identifier\":\"101\",\"residents\":["
                + "{\"userId\":\"" + resident + "\",\"fullName\":\"Ana Pérez\",\"active\":false}]}]");
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", unit, resident, "Ana Pérez"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        response.set("[{\"id\":\"" + UUID.randomUUID() + "\",\"identifier\":\"102\",\"residents\":[]},"
                + "{\"id\":\"" + unit + "\",\"identifier\":\"101\",\"residents\":["
                + "{\"userId\":\"" + resident + "\",\"fullName\":\"Ana Pérez\",\"active\":true}]}]");
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", unit, resident, "Nombre distinto"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", UUID.randomUUID(), resident, "Ana Pérez"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        response.set("[{\"id\":\"" + unit + "\",\"identifier\":\"101\",\"residents\":["
                + "{\"fullName\":\"Ana Pérez\",\"active\":true}]}]");
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", unit, null, "Ana Pérez"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void mapsCensusAuthorizationAndUpstreamErrors() {
        UUID unit = UUID.randomUUID();
        UUID resident = UUID.randomUUID();
        for (int[] error : new int[][] {{401, 401}, {403, 403}, {500, 502}}) {
            status.set(error[0]);
            response.set("{}");
            assertThatThrownBy(() -> client().requireActiveResident(
                    UUID.randomUUID(), "Bearer token", unit, resident, "Ana"))
                    .isInstanceOfSatisfying(CheckpointApiException.class,
                            ex -> assertThat(ex.status().value()).isEqualTo(error[1]));
        }
    }

    @Test
    void rejectsInvalidCensusPayloadAndUnavailableCommunity() {
        UUID unit = UUID.randomUUID();
        UUID resident = UUID.randomUUID();
        status.set(200);
        response.set("null");
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", unit, resident, "Ana"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
        response.set("[{\"id\":\"" + unit + "\",\"identifier\":\"101\",\"residents\":null}]");
        assertThatThrownBy(() -> client().requireActiveResident(
                UUID.randomUUID(), "Bearer token", unit, resident, "Ana"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
        assertThatThrownBy(() -> new CommunityAuthorizationClient("http://127.0.0.1:1", "test-key")
                .requireActiveResident(UUID.randomUUID(), "Bearer token", unit, resident, "Ana"))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
}
