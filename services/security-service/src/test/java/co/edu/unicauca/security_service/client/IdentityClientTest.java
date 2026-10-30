package co.edu.unicauca.security_service.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class IdentityClientTest {
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void returnsFullGuardName() throws IOException {
        server = server(200, "{\"publicId\":\"00000000-0000-0000-0000-000000000001\",\"nombres\":\" Carlos \",\"apellidos\":\" Pérez \",\"email\":\"guard@test.com\"}");
        IdentityClient client = new IdentityClient("http://localhost:" + server.getAddress().getPort(), "secret");

        assertThat(client.guardName(UUID.fromString("00000000-0000-0000-0000-000000000001")))
                .isEqualTo("Carlos Pérez");
    }

    @Test
    void returnsNullWithoutIdOrInternalKey() {
        IdentityClient client = new IdentityClient("http://localhost:1", "");
        assertThat(client.guardName(null)).isNull();
        assertThat(client.guardName(UUID.randomUUID())).isNull();
    }

    @Test
    void returnsNullWhenIdentityFails() throws IOException {
        server = server(500, "error");
        IdentityClient client = new IdentityClient("http://localhost:" + server.getAddress().getPort(), "secret");

        assertThat(client.guardName(UUID.randomUUID())).isNull();
    }

    private HttpServer server(int status, String body) throws IOException {
        HttpServer result = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        result.createContext("/api/users/internal", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        result.start();
        return result;
    }
}
