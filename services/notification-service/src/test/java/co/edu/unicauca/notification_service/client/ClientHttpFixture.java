package co.edu.unicauca.notification_service.client;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

final class ClientHttpFixture implements AutoCloseable {

    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private HttpServer server;

    void start(int status, String body) throws IOException {
        startWithDelay(status, body, 0);
    }

    void startDelayed(int status, String body, long millis) throws IOException {
        startWithDelay(status, body, millis);
    }

    RestClient client() {
        return restClient("http://127.0.0.1:" + port(), Duration.ofSeconds(2), Duration.ofSeconds(3));
    }

    RestClient restClient(String baseUrl, Duration connect, Duration read) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(connect).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(read);
        return RestClient.builder().requestFactory(factory).baseUrl(baseUrl).build();
    }

    int port() {
        return server.getAddress().getPort();
    }

    AtomicReference<String> authorization() {
        return authorization;
    }

    AtomicReference<String> requestPath() {
        return path;
    }

    @Override
    public void close() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void startWithDelay(int status, String body, long millis) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        server.createContext("/", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            path.set(exchange.getRequestURI().getPath());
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
}
